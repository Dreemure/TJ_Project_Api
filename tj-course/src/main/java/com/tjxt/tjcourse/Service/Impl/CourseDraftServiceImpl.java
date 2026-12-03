package com.tjxt.tjcourse.Service.Impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper;
import com.tjxt.tjcommon.Cache.RedisCacheHelper;
import com.tjxt.tjcommon.Constants.ErrorInfo;
import com.tjxt.tjcommon.Constants.MqConstants;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.BizIllegalException;
import com.tjxt.tjcommon.Exceptions.DbException;
import com.tjxt.tjcommon.Exceptions.OptimisticLockConflictException;
import com.tjxt.tjcommon.Utils.*;
import com.tjxt.tjcourse.Constants.CourseConstants;
import com.tjxt.tjcourse.Constants.CourseCacheKeys;
import com.tjxt.tjcourse.Constants.CourseErrorInfo;
import com.tjxt.tjcourse.Constants.CourseStatus;
import com.tjxt.tjcourse.Entity.*;
import com.tjxt.tjcourse.Mapper.*;
import com.tjxt.tjcourse.Model.Dto.CourseBaseInfoSaveDTO;
import com.tjxt.tjcourse.Model.Query.CourseCategoryCountRow;
import com.tjxt.tjcourse.Model.Vo.CourseBaseInfoVO;
import com.tjxt.tjcourse.Model.Vo.CourseSaveVO;
import com.tjxt.tjcourse.Model.Vo.NameExistVO;
import com.tjxt.tjcourse.Service.*;
import com.tjxt.tjcourse.Utils.CourseIdBloomFilter;
import com.tjxt.tjmicroservice.Client.ExamGrpcClient;
import com.tjxt.tjmicroservice.Client.LearningGrpcClient;
import com.tjxt.tjmicroservice.Client.TradeGrpcClient;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.Course.CourseDTO;
import com.tjxt.tjmicroservice.Model.Dto.Course.CoursePurchaseInfoDTO;
import com.tjxt.tjmicroservice.Model.Dto.Exam.QuestionBizDTO;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import jakarta.validation.ValidatorFactory;
import org.apache.seata.spring.annotation.GlobalTransactional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * <p>
 * 草稿课程 服务实现类
 * </p>
 */
@Service
public class CourseDraftServiceImpl extends ServiceImpl<CourseDraftMapper, CourseDraft> implements ICourseDraftService {

    @Autowired
    private RedisCacheHelper cacheHelper;

    @Autowired
    private CourseIdBloomFilter courseIdBloomFilter;

    @Autowired
    private CourseDraftQueryMapper courseDraftQueryMapper;

    @Autowired
    private CourseMapper courseMapper;

    @Autowired
    private ICourseService courseService;

    @Autowired
    private CourseContentDraftMapper courseContentDraftMapper;

    @Autowired
    private CourseContentMapper courseContentMapper;

    @Autowired
    private ValidatorFactory validatorFactory;

    @Autowired
    private ICourseCatalogueDraftService courseCatalogueDraftService;

    @Autowired
    private ICourseTeacherDraftService courseTeacherDraftService;

    @Autowired
    private CourseCatalogueDraftMapper courseCatalogueDraftMapper;

    @Autowired
    private CourseTeacherDraftMapper courseTeacherDraftMapper;

    @Autowired
    private CourseCataSubjectDraftMapper courseCataSubjectDraftMapper;

    @Autowired
    private UserGrpcClient userClient;

    @Autowired
    private ICategoryService categoryService;

    @Autowired
    private StreamMqHelper mqHelper;

    @Autowired
    private TradeGrpcClient tradeClient;

    @Autowired
    private ExamGrpcClient examClient;

    @Autowired
    private LearningGrpcClient learningClient;

    @Override
    @Transactional(propagation = Propagation.REQUIRED, rollbackFor = {DbException.class, Exception.class})
    public CourseSaveVO save(CourseBaseInfoSaveDTO courseBaseInfoSaveDTO) {
        List<Long> categoryIdList = null;
        Course course = null;
        //1.数据校验
        if (courseBaseInfoSaveDTO.getId() == null) {
            //1.1新增数据调起数据校验器
            ViolationUtils.process(validatorFactory.getValidator().validate(courseBaseInfoSaveDTO));
            //1.1.2.校验课程分类
            categoryIdList = categoryService.checkCategory(courseBaseInfoSaveDTO.getThirdCateId());
        } else {
            //1.2.未上架课程校验
            course = courseMapper.selectById(courseBaseInfoSaveDTO.getId());
            if (course == null) {
                //1.2.1.未上架课程校验请求参数
                ViolationUtils.process(validatorFactory.getValidator().validate(courseBaseInfoSaveDTO));
                //1.2.2.同名课程判空
                checkSameCourse(courseBaseInfoSaveDTO.getId(), courseBaseInfoSaveDTO.getName());
                //1.2.3.校验课程分类
                categoryIdList = categoryService.checkCategory(courseBaseInfoSaveDTO.getThirdCateId());
            }
        }

        CourseDraft courseDraft = new CourseDraft();
        //2.数据封装
        //2.1.content数据封装 课程介绍、课程细节、适用人群
        CourseContentDraft courseContentDraft = new CourseContentDraft();
        courseContentDraft.setCourseIntroduce(courseBaseInfoSaveDTO.getIntroduce());
        courseContentDraft.setCourseDetail(courseBaseInfoSaveDTO.getDetail());
        courseContentDraft.setUsePeople(courseBaseInfoSaveDTO.getUsePeople());
        //2.2.课程封面和课程下架时间
        courseDraft.setCoverUrl(courseBaseInfoSaveDTO.getCoverUrl());
        courseDraft.setPurchaseEndTime(courseBaseInfoSaveDTO.getPurchaseEndTime());
        //2.3.未上架数据封装，已上架课程不能修改字段
        if (course == null) {
            //2.3.1.课程价格
            courseDraft.setPrice(NumberUtils.null2Zero(courseBaseInfoSaveDTO.getPrice()));
            //2.3.2.课程有效期
            courseDraft.setValidDuration(courseBaseInfoSaveDTO.getValidDuration());
            //2.3.3.课程状态
            courseDraft.setStatus(CourseStatus.NO_UP_SHELF.getStatus());
            //2.3.4.一级课程分类id
            courseDraft.setFirstCateId(categoryIdList.get(0));
            //2.3.5.二级课程分类id
            courseDraft.setSecondCateId(categoryIdList.get(1));
            //2.3.6.三级课程分类id
            courseDraft.setThirdCateId(categoryIdList.get(2));
            //2.3.7.售卖模式
            courseDraft.setFree(courseBaseInfoSaveDTO.getFree() ? 1 : 0);
            //2.3.8.课程名称
            courseDraft.setName(courseBaseInfoSaveDTO.getName());
        }

        //3.操作
        if (courseBaseInfoSaveDTO.getId() == null) {
            //3.1.新增课程草稿
            //3.1.1.新生成课程id
            Long id = IdWorker.getId();
            //3.1.2.设置课程id
            courseContentDraft.setId(id);
            courseDraft.setId(id);
            //3.1.3.设置课程编辑进度
            courseDraft.setStep(CourseConstants.CourseStep.BASE_INFO);
            //3.1.4.插入课程草稿
            courseDraft.setVersion(0);
            baseMapper.insert(courseDraft);
            //3.1.5.插入课程草稿内容
            courseContentDraftMapper.insert(courseContentDraft);
        } else {
            //3.2.编辑课程草稿
            //3.2.1.设置课程id
            courseContentDraft.setId(courseBaseInfoSaveDTO.getId());
            courseDraft.setId(courseBaseInfoSaveDTO.getId());
            //3.2.2.更新课程草稿
            updateDraft(courseDraft, courseBaseInfoSaveDTO.getVersion());
            //3.2.3.更新课程草稿内容
            courseContentDraftMapper.updateById(courseContentDraft);
        }
        //4.返回课程新增dto
        return CourseSaveVO
                .builder()
                .id(courseDraft.getId())
                .version(courseDraft.getVersion())
                .build();
    }

    /**
     * 读取课程基础信息。
     *
     * @param id 课程草稿 ID
     * @param see 是否see
     * @return 课程基础信息
     */
    @Transactional(readOnly = true)
    public CourseBaseInfoVO getCourseBaseInfo(Long id, Boolean see) {

        CourseBaseInfoVO courseBaseInfoVO = null;
        if (see) {
            //1.查询课程信息
            Course course = courseMapper.selectById(id);
            if (course != null) {
                //1.1.查询课程对应的报名购买人数和退款人数
                CoursePurchaseInfoDTO coursePurchaseInfoDTO = tradeClient.getPurchaseInfoOfCourse(id);
                //1.2.组装数据
                courseBaseInfoVO = BeanUtils.toBean(course, CourseBaseInfoVO.class);
                //1.3.查询课程内容
                CourseContent courseContent = courseContentMapper.selectById(id);
                //1.4.设置课程评分
                courseBaseInfoVO.setCoureScore(NumberUtils.div(NumberUtils.null2Zero(course.getScore()) * 1.0, 10, 2));
                //1.5.设置报名人数
                courseBaseInfoVO.setEnrollNum(coursePurchaseInfoDTO.getEnrollNum());
                //1.6.设置学习人数
                courseBaseInfoVO.setStudyNum(learningClient.countLearningLessonByCourse(id));
                //1.7.设置退款人数
                courseBaseInfoVO.setRefundNum(coursePurchaseInfoDTO.getRefundNum());
                //1.8.设置实付金额
                courseBaseInfoVO.setRealPayAmount(coursePurchaseInfoDTO.getRealPayAmount());
                //1.9.设置课程详情
                courseBaseInfoVO.setDetail(courseContent.getCourseDetail());
                //1.10.设置课程介绍
                courseBaseInfoVO.setIntroduce(courseContent.getCourseIntroduce());
                //1.11.设置课程适用人群
                courseBaseInfoVO.setUsePeople(courseContent.getUsePeople());
                //1.12.设置小节总数量
                courseBaseInfoVO.setCataTotalNum(course.getSectionNum());
            }
        }
        //2.查询草稿信息
        if (courseBaseInfoVO == null) {
            //2.1.查询草稿课程信息
            CourseDraft courseDraft = baseMapper.selectById(id);
            //2.2.有草稿课程信息
            if (courseDraft != null) {
                //2.3.组装课程信息
                courseBaseInfoVO = BeanUtils.toBean(courseDraft, CourseBaseInfoVO.class);
                //2.4.查询课程内容信息
                CourseContentDraft courseContentDraft = courseContentDraftMapper.selectById(id);
                //2.5.设置课程详情
                courseBaseInfoVO.setDetail(courseContentDraft.getCourseDetail());
                //2.6.设置课程介绍
                courseBaseInfoVO.setIntroduce(courseContentDraft.getCourseIntroduce());
                //2.7.适用人群
                courseBaseInfoVO.setUsePeople(courseContentDraft.getUsePeople());
                //2.8.课程章节数
                courseBaseInfoVO.setCataTotalNum(courseDraft.getSectionNum());
                //2.9.设置课程评分
                courseBaseInfoVO.setCoureScore(0d);
                //2.10.设置报名人数
                courseBaseInfoVO.setEnrollNum(0);
                //2.11.设置学习人数
                courseBaseInfoVO.setStudyNum(0);
                //2.12.设置退款人数
                courseBaseInfoVO.setRefundNum(0);
                //2.13.设置实付金额
                courseBaseInfoVO.setRealPayAmount(0);
            }
        }
        if(courseBaseInfoVO == null){
            return new CourseBaseInfoVO();
        }

        //3.查询创建者，更新者姓名
        List<UserDTO> userDTOS = userClient.queryUserByIds(
                Arrays.asList(courseBaseInfoVO.getCreater(), courseBaseInfoVO.getUpdater())
                        .stream()
                        .distinct()
                        .collect(Collectors.toList())
        );
        if (CollUtils.isNotEmpty(userDTOS)) {
            //3.1.创建者，更新至id+name映射关系
            Map<Long, String> operatorMap = userDTOS
                    .stream()
                    .collect(Collectors.toMap(UserDTO::getId, UserDTO::getName));
            //3.2.设置创建者姓名
            courseBaseInfoVO.setCreaterName(operatorMap.get(courseBaseInfoVO.getCreater()));
            //3.3.设置更新者姓名
            courseBaseInfoVO.setUpdaterName(operatorMap.get(courseBaseInfoVO.getUpdater()));
        }

        //4.课程分类信息
        List<Category> categories = categoryService.queryByIds(
                Arrays.asList(courseBaseInfoVO.getFirstCateId(),
                        courseBaseInfoVO.getSecondCateId(),
                        courseBaseInfoVO.getThirdCateId()));
        if (CollUtils.isNotEmpty(categories)) {
            //4.1分类id和名称关系
            Map<Long, String> categoryIdAndName = categories
                    .stream()
                    .collect(Collectors.toMap(Category::getId, Category::getName));
            //4.2.设置课程分类名称
            courseBaseInfoVO.setCateNames(
                    StringUtils.format("{}/{}/{}",
                            categoryIdAndName.get(courseBaseInfoVO.getFirstCateId()),
                            categoryIdAndName.get(courseBaseInfoVO.getSecondCateId()),
                            categoryIdAndName.get(courseBaseInfoVO.getThirdCateId()))
            );
        }
        return courseBaseInfoVO;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void advanceVersion(Long id, Integer version) {
        updateDraft(new CourseDraft().setId(id), version);
    }

    /**
     * 读取草稿版本。
     *
     * @param id 课程草稿 ID
     * @return 草稿记录当前的版本号
     * @throws OptimisticLockConflictException 草稿已经不存在时
     */
    @Transactional(readOnly = true)
    public Integer getDraftVersion(Long id) {
        CourseDraft draft = baseMapper.selectOne(Wrappers.lambdaQuery(CourseDraft.class)
                .select(CourseDraft::getVersion)
                .eq(CourseDraft::getId, id));
        if (draft == null) {
            throw new OptimisticLockConflictException();
        }
        return draft.getVersion();
    }

    private void updateDraft(CourseDraft draft, Integer version) {
        if (version == null || version < 0) {
            throw new BadRequestException("请提供有效的课程草稿版本");
        }
        draft.setVersion(version);
        if (baseMapper.updateById(draft) != 1) {
            throw new OptimisticLockConflictException();
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void updateStep(Long id, Integer step) {
        CourseDraft draft = baseMapper.selectById(id);
        var update = Wrappers.lambdaUpdate(CourseDraft.class)
                .eq(CourseDraft::getId, id)
                .set(CourseDraft::getStep, Math.max(draft.getStep(), step));
        if (CourseConstants.CourseStep.CATALOGUE == step ||
                CourseConstants.CourseStep.SUBJECT == step) {
            update.set(CourseDraft::getSectionNum, courseCatalogueDraftService.totalSectionNums(id));
        }
        // 调用方已通过版本校验，同一事务持有草稿行的写锁。
        baseMapper.update(null, update);
    }

    @Override
    @GlobalTransactional(timeoutMills = 60000, rollbackFor = Exception.class)
    @Transactional(propagation = Propagation.REQUIRED, rollbackFor = {DbException.class, Exception.class})
    public void upShelf(Long id, Integer version) {
        // 重新上架与下架、自动完结都先锁正式课程，再操作草稿。
        // 首次上架无需锁尚不存在的正式课程行，避免在 InnoDB 中持有间隙锁。
        var courseQuery = Wrappers.lambdaQuery(Course.class).eq(Course::getId, id);
        Course course = courseMapper.exists(courseQuery)
                ? courseMapper.selectOne(courseQuery.last("FOR UPDATE"))
                : null;
        updateDraft(new CourseDraft().setId(id), version);
        CourseDraft courseDraft = baseMapper.selectById(id);
        boolean isFirstUpShelf = (course == null);

        // 2.校验课程
        checkBeforeUpShelf(id, courseDraft, course);

        //3.计算每个章节的课时视频时长
        Map<Long, Integer> mediaDurations = courseCatalogueDraftService.calculateMediaDuration(id);
        //3.1.计算课程视屏总时长
        int totalMediaDuration = mediaDurations
                .values()
                .stream()
                .mapToInt(p -> p)
                .sum();


        // 组装课程基本信息和课程内容。
        CourseContentDraft courseContentDraft = courseContentDraftMapper.selectById(id);
        CourseContent courseContent = BeanUtils.toBean(courseContentDraft, CourseContent.class);
        Course courseToShelf = BeanUtils.toBean(courseDraft, Course.class);
        //4.4.1.课程视频总时长
        courseToShelf.setMediaDuration(totalMediaDuration);
        //4.4.2.课程有效期月数
        courseToShelf.setValidDuration(courseDraft.getValidDuration());
        //4.4.3.课程发布时间
        courseToShelf.setPublishTime(DateUtils.now());
        //4.4.4.课程状态设置为已上架
        courseToShelf.setStatus(CourseStatus.SHELF.getStatus());
        //4.4.5.课程发布次数
        int publishTimes = (course == null) ?
                1 : NumberUtils.null2Zero(course.getPublishTimes()) + 1;
        courseToShelf.setPublishTimes(publishTimes);
        // 正式课程沿用草稿版本，下次下架时继续递增。
        courseToShelf.setVersion(isFirstUpShelf ? courseDraft.getVersion()
                : Math.max(course.getVersion() + 1, courseDraft.getVersion()));

        //4.5.首次上架
        if (isFirstUpShelf) {
            courseToShelf.setScore(0);
            //4.5.1.插入课程内容信息
            int result = courseContentMapper.insert(courseContent);
            if (result <= 0) {
                throw new DbException(ErrorInfo.Msg.DB_UPDATE_EXCEPTION);
            }
            //4.5.2.插入课程基本信息
            result = courseMapper.insert(courseToShelf);
            if (result <= 0) {
                throw new DbException(ErrorInfo.Msg.DB_UPDATE_EXCEPTION);
            }
        } else {
            //4.6.再次上架
            //4.6.1.更新正式课程内容信息
            int result = courseContentMapper.updateById(courseContent);
            if (result <= 0) {
                throw new DbException(ErrorInfo.Msg.DB_UPDATE_EXCEPTION);
            }
            //4.6.2.更新正式课程基本信息
            result = courseMapper.updatePublishedCourse(courseToShelf, course.getVersion());
            if (result != 1) {
                throw new OptimisticLockConflictException();
            }
        }

        // 两张课程主表的版本都已校验，可以发布子表并同步题库。
        courseTeacherDraftService.copyToShelf(id, isFirstUpShelf);
        courseCatalogueDraftService.copyToShelf(id, isFirstUpShelf);
        courseCatalogueDraftService.copySubjectToShelf(id, isFirstUpShelf);
        baseMapper.deleteById(id);
        courseContentDraftMapper.deleteDraftContent(id);
        courseIdBloomFilter.add(id);
        //5.课程上架mq
        mqHelper.send(MqConstants.Binding.COURSE_UP_OUT, id);
        invalidateCourseCaches(id);
    }

    /**
     * 检查课程草稿是否满足上架条件。
     *
     * @param id 课程草稿 ID
     */
    @Transactional(readOnly = true)
    public void checkBeforeUpShelf(Long id) {
        checkBeforeUpShelf(id, baseMapper.selectById(id), courseMapper.selectById(id));
    }

    private void checkBeforeUpShelf(Long id, CourseDraft courseDraft, Course course) {
        //2.课程校验
        //2.1.课程上架幂等校验
        if (courseDraft == null && course != null) {
            throw new BizIllegalException(CourseErrorInfo.Msg.COURSE_UP_SHELF_AREADY);
        }
        //2.2.课程id不存在的课程无法上架
        if (courseDraft == null) {
            throw new BizIllegalException(CourseErrorInfo.Msg.COURSE_UP_SHELF_NOT_FOUND_COURSE);

        }
        //2.3.草稿信息不完整无法上架
        if (courseDraft.getStep() != CourseConstants.CourseStep.TEACHER) {
            throw new BizIllegalException(CourseErrorInfo.Msg.COURSE_UP_SHELF_INFO_INCOMPLETE);
        }
        //课程
        //2.4.已上架/已完结课程不能上架
        if (course != null && !Objects.equals(course.getStatus(), CourseStatus.DOWN_SHELF.getStatus())) {
            throw new BizIllegalException(CourseErrorInfo.Msg.COURSE_UP_SHELF_STATE_WRONG);
        }
        //2.5.校验课程结束时间
        if(courseDraft.getPurchaseEndTime().isBefore(DateUtils.now())){
            throw new BizIllegalException(CourseErrorInfo.Msg.COURSE_UP_SHELF_PURCHASE_ILLEGAL);
        }
        //2.6.首次上架校验逻辑
        if (course == null) {
            //2.5.1.统计同名的课程数量
            int sameNameNum = courseMapper.countSameName(courseDraft.getName());
            //2.5.2.有同名课程不能上架
            if (sameNameNum > 0) {
                throw new BadRequestException(CourseErrorInfo.Msg.COURSE_SAVE_NAME_EXISTS);
            }
        }
        //2.7.校验课程目录
        courseCatalogueDraftService.checkCataInfoImplated(id);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED, rollbackFor = {DbException.class, Exception.class})
    public void downShelf(Long id, Integer version) {
        //1.查询课程基本信息
        Course course = courseService.getById(id);
        //1.1课程状态判断
        if (course != null && version != null && !Objects.equals(course.getVersion(), version)) {
            throw new OptimisticLockConflictException();
        }
        if (course == null || !CourseStatus.SHELF.getStatus().equals(course.getStatus())) {
            throw new BizIllegalException(CourseErrorInfo.Msg.COURSE_DOWN_SHELF_FAILD);
        }
        //2.先更新课程状态
        courseService.updateStatus(id, CourseStatus.DOWN_SHELF.getStatus(), version);
        //3.课程基本信息和内容信息copy到草稿中
        baseMapper.insertFromCourse(id);
        //4.课程内容copy到草稿中
        courseContentDraftMapper.insertFromCourseContent(id);
        //5.目录内容copy到草稿中
        courseCatalogueDraftMapper.insertFromCourseCatalogue(id);
        //6.课程题目copy到草稿中
        copySubject2Draft(id);
        //7.课程老师copy到草稿中
        courseTeacherDraftMapper.insertFromCourseTeacher(id);
        //8.下架mq广播
        mqHelper.send(MqConstants.Binding.COURSE_DOWN_OUT, id);
        invalidateCourseCaches(id);
    }

    /**
     * 把已发布课程的题目关联复制到草稿。
     *
     * @param courseId 课程 ID
     */
    public void copySubject2Draft(Long courseId) {
        // 1.查询课程有关的小节信息
        List<Long> sectionIds = courseCatalogueDraftMapper.getSectionIdByCourseId(courseId);
        if (CollUtils.isEmpty(sectionIds)) {
            log.error("课程小节数据为空");
            return;
        }
        // 2.查询题目关系
        List<QuestionBizDTO> qbs = examClient.queryQuestionIdsByBizIds(sectionIds);
        if (CollUtils.isEmpty(qbs)) {
            return;
        }
        List<CourseCataSubjectDraft> list = qbs.stream().map(q -> new CourseCataSubjectDraft()
                .setCourseId(courseId).setCataId(q.getBizId()).setSubjectId(q.getQuestionId())
        ).collect(Collectors.toList());
        // 3.保存到草稿表
        courseCataSubjectDraftMapper.batchInsert(list);
    }

    /**
     * 按指定 ID读取课程数据。
     *
     * @param id 课程草稿 ID
     * @return 课程
     */
    @Transactional(readOnly = true)
    public CourseDTO getCourseDTOById(Long id) {
        //1.查询课程草稿基础信息
        CourseDraft courseDraft = baseMapper.selectById(id);
        //1.1.判空
        if (courseDraft == null) {
            return new CourseDTO();
        }
        //2.查询课程老师列表，并去序号的第一个
        LambdaQueryWrapper<CourseTeacherDraft> queryWrapper =
                Wrappers.lambdaQuery(CourseTeacherDraft.class)
                        .eq(CourseTeacherDraft::getCourseId, id)
                        .orderBy(true, false, CourseTeacherDraft::getCIndex)
                        .last(true, "limit 1");
        //2.1.查询课程老师信息
        CourseTeacherDraft courseTeacherDraft = courseTeacherDraftMapper.selectOne(queryWrapper);
        //3.组装数据
        CourseDTO courseDTO = BeanUtils.toBean(courseDraft, CourseDTO.class);
        //3.1.设置课程分类，一级、二级、三级课程分类
        courseDTO.setCategoryIdLv1(courseDraft.getFirstCateId());
        courseDTO.setCategoryIdLv2(courseDraft.getSecondCateId());
        courseDTO.setCategoryIdLv3(courseDraft.getThirdCateId());
        //3.2.设置课程视频播放总时长
        courseDTO.setDuration(courseDraft.getMediaDuration());
        //3.3.设置课程总小节数
        courseDTO.setSections(courseDraft.getSectionNum());
        //3.4.设置课程教师id
        if (courseTeacherDraft != null) {
            courseDTO.setTeacher(courseTeacherDraft.getTeacherId());
        } else {
            courseDTO.setTeacher(0L);
        }

        return courseDTO;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED, rollbackFor = {DbException.class, Exception.class})
    public void delete(Long id) {
        //1.删除课程草稿
        baseMapper.deleteById(id);
        //2.删除课程内容草稿
        courseContentDraftMapper.deleteDraftContent(id);
        //3.删除课程题目关系草稿
        courseCataSubjectDraftMapper.deleteByCourseId(id);
        //4.删除课程目录草稿
        courseCatalogueDraftMapper.deleteByCourseId(id, Arrays.asList(
                CourseConstants.CataType.CHAPTER,
                CourseConstants.CataType.SECTION,
                CourseConstants.CataType.PRATICE
        ));
        //5.删除课程老师关系草稿
        courseTeacherDraftMapper.deleteByCourseId(id);
        invalidateCourseCaches(id);
    }

    private void invalidateCourseCaches(Long courseId) {
        List<String> keys = new ArrayList<>(CourseCacheKeys.allOfCourse(courseId));
        keys.addAll(CourseCacheKeys.categoryAggregates());
        cacheHelper.evictAllAfterCommit(keys);
    }

    /**
     * 检查草稿课程名称是否可用。
     *
     * @param name 传入的名称
     * @param id 课程草稿 ID
     * @return 名称exist
     */
    @Transactional(readOnly = true)
    public NameExistVO checkName(String name, Long id) {
        return new NameExistVO(courseDraftQueryMapper.countByName(name, id) > 0);
    }

    /**
     * 查询是否存在符合条件的课程草稿。
     *
     * @param idList 传入的 ID列表
     * @return 查到的草稿课程 ID 集合，没有匹配项时返回 {@code null}
     */
    @Transactional(readOnly = true)
    public List<Long> queryExists(List<Long> idList) {
        //1.查询草稿课程基础信息列表
        List<CourseDraft> courses = baseMapper.selectBatchIds(idList);
        //1.1.草稿课程信息列表判空
        if (CollUtils.isEmpty(courses)) {
            return null;
        }
        //2.组装数据
        return courses.stream()
                .map(CourseDraft::getId)
                .collect(Collectors.toList());
    }

    /**
     * 统计指定分类下的草稿课程数量。
     *
     * @return 本次操作汇总得到的键值结果
     */
    @Transactional(readOnly = true)
    public Map<Long, Integer> countCourseNumOfCategory() {
        return courseDraftQueryMapper.countCourseNumOfCategory().stream()
                .collect(Collectors.toMap(
                        CourseCategoryCountRow::getCategoryId,
                        CourseCategoryCountRow::getCourseCount));
    }

    private void checkSameCourse(Long id, String name) {
        //1.查询正式环境是否有同名课程
        int countSameNameNum = courseMapper.countSameName(name);
        //1.1.同名课程数据判0
        if (countSameNameNum > 0) { //名称已经存在，提交时做双重校验
            throw new BadRequestException(CourseErrorInfo.Msg.COURSE_SAVE_NAME_EXISTS);
        }
        //2.查询正式环境是否有同名课程
        countSameNameNum = baseMapper.countByNameAndId(name, id);
        //2.1.同名课程数据判0
        if (countSameNameNum > 0) {
            throw new BadRequestException(CourseErrorInfo.Msg.COURSE_SAVE_NAME_EXISTS);
        }
    }
}

