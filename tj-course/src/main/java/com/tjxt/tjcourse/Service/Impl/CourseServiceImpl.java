package com.tjxt.tjcourse.Service.Impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.alibaba.fastjson2.TypeReference;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper;
import com.tjxt.tjcommon.Cache.RedisCacheHelper;
import com.tjxt.tjcommon.Constants.ErrorInfo;
import com.tjxt.tjcommon.Constants.MqConstants;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.DbException;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.*;
import com.tjxt.tjcourse.Constants.CourseErrorInfo;
import com.tjxt.tjcourse.Constants.CourseStatus;
import com.tjxt.tjcourse.Constants.CourseCacheKeys;
import com.tjxt.tjcourse.Entity.Category;
import com.tjxt.tjcourse.Entity.Category3PO;
import com.tjxt.tjcourse.Entity.Course;
import com.tjxt.tjcourse.Entity.CourseTeacher;
import com.tjxt.tjcourse.Mapper.CourseDraftMapper;
import com.tjxt.tjcourse.Mapper.CourseMapper;
import com.tjxt.tjcourse.Mapper.CourseTeacherMapper;
import com.tjxt.tjcourse.Model.Dto.CoursePageQuery;
import com.tjxt.tjcourse.Model.Dto.CourseSimpleInfoListDTO;
import com.tjxt.tjcourse.Model.Vo.*;
import com.tjxt.tjcourse.Service.*;
import com.tjxt.tjcourse.Utils.CourseIdBloomFilter;
import com.tjxt.tjmicroservice.Client.ExamGrpcClient;
import com.tjxt.tjmicroservice.Client.LearningGrpcClient;
import com.tjxt.tjmicroservice.Client.TradeGrpcClient;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.Course.*;
import com.tjxt.tjmicroservice.Model.Dto.IdAndNumDTO;
import com.tjxt.tjmicroservice.Model.Dto.Leanring.LearningLessonDTO;
import com.tjxt.tjmicroservice.Model.Dto.Leanring.LearningRecordDTO;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import lombok.extern.slf4j.Slf4j;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * <p>
 * 草稿课程 服务实现类
 * </p>
 */
@Service
@Slf4j
public class CourseServiceImpl extends ServiceImpl<CourseMapper, Course> implements ICourseService {

    private static final Duration COURSE_INFO_TTL = Duration.ofMinutes(15);
    private static final Duration COURSE_CATALOGUE_TTL = Duration.ofMinutes(30);
    private static final Duration COURSE_TEACHER_TTL = Duration.ofMinutes(30);
    private static final Duration CATEGORY_AGGREGATE_TTL = Duration.ofMinutes(10);
    private static final Duration NULL_TTL = Duration.ofSeconds(45);

    @Autowired
    private RedisCacheHelper cacheHelper;

    @Autowired
    private CourseIdBloomFilter courseIdBloomFilter;

    @Autowired
    private CourseTeacherMapper courseTeacherMapper;

    @Autowired
    private CourseDraftMapper courseDraftMapper;

    @Autowired
    private ICourseDraftService courseDraftService;

    @Autowired
    private StreamMqHelper mqHelper;

    @Autowired
    private ICourseCatalogueService courseCatalogueService;

    @Autowired
    private ICourseTeacherService courseTeacherService;

    @Autowired
    private ICategoryService categoryService;

    @Autowired
    private UserGrpcClient userClient;

    @Autowired
    private TradeGrpcClient tradeClient;

    @Autowired
    private ExamGrpcClient examClient;

    @Autowired
    private LearningGrpcClient learningClient;

    /**
     * Redis 重启或首次部署后，用正式课程表重建过滤器，避免把已有课程误判为不存在。
     */
    @PostConstruct
    public void warmCourseIdBloomFilter() {
        if (courseIdBloomFilter.isReady()) {
            return;
        }
        try {
            List<Object> ids = baseMapper.selectObjs(Wrappers.<Course>query().select(Course::getId));
            ids.forEach(value -> {
                if (value instanceof Number number) {
                    courseIdBloomFilter.add(number.longValue());
                }
            });
            courseIdBloomFilter.markReady();
            log.info("课程 ID 布隆过滤器初始化完成，课程数量={}", ids.size());
        } catch (RuntimeException ex) {
            log.warn("课程 ID 布隆过滤器初始化失败，本次请求将继续回源查询", ex);
        }
    }

    /**
     * Redis 在服务启动时不可用时，定时重试全量重建。
     */
    @Scheduled(fixedDelayString = "${tj.course.bloom.refresh-interval:60s}", initialDelayString = "${tj.course.bloom.initial-delay:60s}")
    public void refreshCourseIdBloomFilter() {
        if (!courseIdBloomFilter.isReady()) {
            warmCourseIdBloomFilter();
        }
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED, rollbackFor = {DbException.class, Exception.class})
    public void updateStatus(Long id, Integer status) {
        //1.组装数据
        Course course = new Course();
        course.setId(id);
        course.setStatus(status);
        course.setUpdateTime(LocalDateTime.now());
        //2.更新数据
        int result = baseMapper.updateById(course);
        //3.判断直接条数是1条
        if (result != 1) {
            throw new DbException(ErrorInfo.Msg.DB_UPDATE_EXCEPTION);
        }
        invalidateCourseCaches(id);
    }

    @Override
    public CourseDTO getCourseDTOById(Long id) {
        // 1.查询课程信息
        Course course = baseMapper.selectById(id);
        //1.1判空
        if (course == null) {
            return null;
        }
        //2.教师查询条件
        LambdaQueryWrapper<CourseTeacher> queryWrapper =
                Wrappers.lambdaQuery(CourseTeacher.class)
                        .eq(CourseTeacher::getCourseId, id)
                        .orderBy(true, false, CourseTeacher::getCIndex)
                        .last(true, "limit 1");
        // 2.查询教师
        List<CourseTeacher> courseTeachers = courseTeacherMapper.selectList(queryWrapper);

        // 3.课程数据封装
        CourseDTO courseDTO = BeanUtils.toBean(course, CourseDTO.class);
        //3.1.一级课程分类
        courseDTO.setCategoryIdLv1(course.getFirstCateId());
        //3.2.二级课程分类
        courseDTO.setCategoryIdLv2(course.getSecondCateId());
        //3.3.三级课程分类
        courseDTO.setCategoryIdLv3(course.getThirdCateId());
        //3.4.媒资信息
        courseDTO.setDuration(course.getMediaDuration());
        //3.5.课程发布时间
        courseDTO.setPublishTime(course.getCreateTime());
        //3.6.课程小节数量
        courseDTO.setSections(course.getSectionNum());
        //3.7.课程第一位老师
        if (CollUtils.isNotEmpty(courseTeachers)) {
            courseDTO.setTeacher(courseTeachers.getFirst().getTeacherId());
        } else {
            courseDTO.setTeacher(0L);
        }

        // 4.统计课程销量
        Map<Long, Integer> peoNumOfCourseMap = tradeClient.countEnrollNumOfCourse(CollUtils.singletonList(id));
        if (CollUtils.isNotEmpty(peoNumOfCourseMap)) {
            courseDTO.setSold(peoNumOfCourseMap.getOrDefault(id, 0));
        }
        //5.返回数据
        return courseDTO;

    }

    @Override
    public void delete(Long id) {
        //1.删除草稿信息
        courseDraftService.delete(id);
        invalidateCourseCaches(id);
        //2.发送删除草稿mq
        mqHelper.send(MqConstants.Binding.COURSE_DELETE_OUT, id);
    }

    @Override
    public List<CourseSimpleInfoDTO> getSimpleInfoList(CourseSimpleInfoListDTO courseSimpleInfoListDTO) {
        //1.课程查询条件
        LambdaQueryWrapper<Course> queryWrapper =
                Wrappers.lambdaQuery(Course.class)
                        .in(CollUtils.isNotEmpty(courseSimpleInfoListDTO.getThirdCataIds()),
                                Course::getThirdCateId, courseSimpleInfoListDTO.getThirdCataIds())
                        .in(CollUtils.isNotEmpty(courseSimpleInfoListDTO.getIds()),
                                Course::getId, courseSimpleInfoListDTO.getIds());
        //2.查询课程
        List<Course> courses = baseMapper.selectList(queryWrapper);
        //3.课程信息转化
        return BeanUtils.copyList(courses, CourseSimpleInfoDTO.class);
    }

    @Override
    public List<Course> queryByCategoryIdAndLevel(Long categoryId, Integer level) {
        //1.课程基本信息查询条件
        LambdaQueryWrapper<Course> queryWrapper =
                Wrappers.lambdaQuery(Course.class)
                        .eq(level == 1, Course::getFirstCateId, categoryId) //一级课程分类
                        .eq(level == 2, Course::getSecondCateId, categoryId) //二级课程分类
                        .eq(level == 3, Course::getThirdCateId, categoryId);//三级课程分类
        //2.查询课程基本信息
        return baseMapper.selectList(queryWrapper);
    }

    @Override
    public NameExistVO checkName(String name, Long id) {
        //1.正式课程同名课程数量
        LambdaQueryWrapper<Course> queryWrapper =
                Wrappers.lambdaQuery(Course.class)
                        .eq(Course::getName, name)
                        .last(id != null, " and id !=" + id);
        //2.统计数量
        int num = Math.toIntExact(baseMapper.selectCount(queryWrapper));
        if (num > 0) {
            return NameExistVO.EXISTED;
        }
        //3.统计草稿课程同名数量
        return courseDraftService.checkName(name, id);
    }

    @Override
    public List<Long> queryExists(List<Long> idList, List<Integer> statusList) {
        //1.指定状态的课程id存在查询条件
        LambdaQueryWrapper<Course> queryWrapper =
                Wrappers.lambdaQuery(Course.class)
                        .in(Course::getId, idList)
                        .in(Course::getStatus, statusList);
        //2.根据条件查询课程
        List<Course> courses = baseMapper.selectList(queryWrapper);
        if (CollUtils.isEmpty(courses)) {
            return null;
        }
        //3.组装数据
        return courses.stream()
                .map(Course::getId)
                .collect(Collectors.toList());
    }

    @Override
    public List<Long> queryCourseIdByName(String name) {
        // 1.查询条件
        LambdaQueryWrapper<Course> queryWrapper =
                Wrappers.lambdaQuery(Course.class)
                        .like(Course::getName, name);
        // 2.查询数据
        List<Course> courses = baseMapper.selectList(queryWrapper);
        // 3.转换出课程id列表
        return courses.stream()
                .map(Course::getId)
                .collect(Collectors.toList());
    }


    @Override
    public CourseAndSectionVO queryCourseAndCatalogById(Long courseId) {
        // 1.获取当前用户
        Long userId = UserContext.getUser();
        // 2.查询课程详情
        CourseFullInfoDTO course = getInfoById(courseId, true, true);
        if (course == null) {
            return null;
        }
        // 3.组织VO
        CourseAndSectionVO vo = new CourseAndSectionVO();
        vo.setId(courseId);
        vo.setName(course.getName());
        vo.setSections(course.getSectionNum());
        vo.setCoverUrl(course.getCoverUrl());
        // 4.查询教师信息
        List<UserDTO> teachers = userClient.queryUserByIds(course.getTeacherIds());
        if (CollUtils.isNotEmpty(teachers)) {
            UserDTO teacher = teachers.getFirst();
            vo.setTeacherName(teacher.getName());
            vo.setTeacherIcon(teacher.getIcon());
        }
        // 5.组装小节信息
        List<CatalogueDTO> catas = course.getChapters();
        List<ChapterVO> chapters = new ArrayList<>(catas.size());
        for (CatalogueDTO c : catas) {
            ChapterVO cv = new ChapterVO();
            cv.setId(c.getId());
            cv.setName(c.getName());
            cv.setIndex(c.getIndex());
            cv.setMediaDuration(c.getMediaDuration());
            List<SectionVO> sections = BeanUtils.copyToList(c.getSections(), SectionVO.class);
            cv.setSections(sections);
            chapters.add(cv);
        }
        vo.setChapters(chapters);
        // 6.查询学习进度
        if (learningClient == null) {
            return vo;
        }
        // 6.1.查询学习记录
        LearningLessonDTO lessonDTO = learningClient.queryLearningRecordByCourse(courseId);
        if (lessonDTO == null) {
            // 没有查询到课表信息，说明是免费试看，直接返回
            return vo;
        }
        vo.setLessonId(lessonDTO.getId());
        if (CollUtils.isEmpty(lessonDTO.getRecords())) {
            // 有课表信息，但是没有学习记录，不用处理进度问题了，直接返回
            return vo;
        }
        List<LearningRecordDTO> records = lessonDTO.getRecords();
        // 6.2.获取最近学习的记录。由于查询时按照学习时间排序，第一条记录就是最近学习的小节记录
        Long latestSectionId = lessonDTO.getLatestSectionId();
        if(latestSectionId == null) {
            latestSectionId = records.getFirst().getSectionId();
        }
        vo.setLatestSectionId(latestSectionId);
        // 6.3.处理记录为一个map
        Map<Long, LearningRecordDTO> rMap = records.stream()
                .collect(Collectors.toMap(LearningRecordDTO::getSectionId, r -> r));
        // 6.4.填充学习进度到章节中
        for (ChapterVO chapter : vo.getChapters()) {
            for (SectionVO section : chapter.getSections()) {
                LearningRecordDTO r = rMap.get(section.getId());
                if (r == null) continue;
                section.setFinished(r.getFinished());
                section.setMoment(r.getMoment());
            }
        }
        return vo;
    }

    @Override
    public List<SubNumAndCourseNumDTO> countSubjectNumAndCourseNumOfTeacher(List<Long> teacherIds) {
        // 1.统计数据
        // 1.1.老师id和课程数量(已上架、已下架、已过期)
        Map<Long, Integer> teacherIdAndCourseNumMap =
                IdAndNumDTO.toMap(baseMapper.countCourseNumOfTeacher(teacherIds));
        // 1.2.待上架
        Map<Long, Integer> teacherIdAndCourseNumMap2 =
                IdAndNumDTO.toMap(courseDraftMapper.countCourseNumOfTeacher(teacherIds));
        // 1.3.统计老师的出题数量
        Map<Long, Integer> teacherIdAndSubjectNumMap = examClient.countSubjectNumOfTeacher(teacherIds);

        // 2.遍历老师id
        List<SubNumAndCourseNumDTO> subNumAndCourseNumDTOS = new ArrayList<>();
        for (Long teacherId : teacherIds) {
            subNumAndCourseNumDTOS.add(new SubNumAndCourseNumDTO(
                    //2.1.设置老师id
                    teacherId,
                    //2.2.设置老师课程数量
                    NumberUtils.null2Zero(teacherIdAndCourseNumMap.get(teacherId)) +
                            NumberUtils.null2Zero(teacherIdAndCourseNumMap2.get(teacherId)),
                    //2.3.设置老师出题数量
                    NumberUtils.null2Zero(teacherIdAndSubjectNumMap.get(teacherId))));
        }
        return subNumAndCourseNumDTOS;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED, rollbackFor = Exception.class)
    public int courseFinished() {
        //1.完结课程查询条件
        LambdaQueryWrapper<Course> queryWrapper =
                Wrappers.lambdaQuery(Course.class)
                        .le(Course::getPurchaseEndTime, LocalDateTime.now())
                        .in(Course::getStatus,
                                List.of(CourseStatus.DOWN_SHELF.getStatus(),
                                        CourseStatus.SHELF.getStatus()));

        //1.2.查询完结课程
        List<Course> courses = baseMapper.selectList(queryWrapper);
        //1.3.完结课程判空
        if (CollUtils.isEmpty(courses)) {
            return 0;
        }
        //2.组装数据
        List<Course> updateCourses = new ArrayList<>();
        for (Course course : courses) {
            Course updateCourse = new Course();
            //2.1.设置课程id
            updateCourse.setId(course.getId());
            //2.2.设置课程状态-已完结
            updateCourse.setStatus(CourseStatus.FINISHED.getStatus());
            updateCourses.add(updateCourse);
        }
        //3.批量完结课程
        updateBatchById(updateCourses);
        //4.发送课程完结mq
        sendFinishedCourse(courses);
        //5.清理草稿
        for (Course course: courses){
            courseDraftService.delete(course.getId());
            invalidateCourseCaches(course.getId());
        }

        return updateCourses.size();
    }

    @Override
    public Map<Long, Integer> countCourseNumOfCategory() {
        return cacheHelper.getOrLoad(
                CourseCacheKeys.categoryCourseCounts(),
                new TypeReference<Map<Long, Integer>>() {
                },
                CATEGORY_AGGREGATE_TTL,
                NULL_TTL,
                () -> {
                    Map<Long, Integer> normal = countNomalCourseNumOfCategory();
                    Map<Long, Integer> draft = courseDraftService.countCourseNumOfCategory();
                    return CollUtils.union(normal, draft);
                });
    }

    @Override
    public List<Long> getCategoryIdListWithCourse() {
        return cacheHelper.getOrLoad(
                CourseCacheKeys.categoryIdsWithCourse(),
                new TypeReference<List<Long>>() {
                },
                CATEGORY_AGGREGATE_TTL,
                NULL_TTL,
                () -> {
                    List<Category3PO> category3s = baseMapper.queryCategoryIdWithCourse();
                    if (CollUtils.isEmpty(category3s)) {
                        return new ArrayList<>();
                    }
                    List<Long> categoryIdList = new ArrayList<>();
                    category3s.forEach(category3 -> category3.setId(categoryIdList));
                    return categoryIdList.stream().distinct().toList();
                });
    }

    @Override
    public Integer countCourseNumOfCategory(Long categoryId) {
        //1.课程统计条件
        LambdaQueryWrapper<Course> queryWrapper =
                Wrappers.lambdaQuery(Course.class)
                        .or().eq(Course::getFirstCateId, categoryId)
                        .or().eq(Course::getSecondCateId, categoryId)
                        .or().eq(Course::getThirdCateId, categoryId);
        //2.统计课程数量
        return Math.toIntExact(baseMapper.selectCount(queryWrapper));
    }

    @Override
    public CourseFullInfoDTO getInfoById(Long id, boolean withCatalogue, boolean withTeachers) {
        if (!courseIdBloomFilter.mightContain(id)) {
            throw new BadRequestException(CourseErrorInfo.Msg.COURSE_CHECK_NOT_EXISTS);
        }
        CourseFullInfoDTO course = cacheHelper.getOrLoad(
                CourseCacheKeys.courseInfo(id),
                new TypeReference<CourseFullInfoDTO>() {
                },
                COURSE_INFO_TTL,
                NULL_TTL,
                () -> {
                    Course entity = baseMapper.selectById(id);
                    if (entity != null) {
                        courseIdBloomFilter.add(entity.getId());
                    }
                    return entity == null ? null : BeanUtils.toBean(entity, CourseFullInfoDTO.class);
                });
        if (course == null) {
            throw new BadRequestException(CourseErrorInfo.Msg.COURSE_CHECK_NOT_EXISTS);
        }

        if (withCatalogue) {
            List<CatalogueDTO> chapters = cacheHelper.getOrLoad(
                    CourseCacheKeys.courseCatalogue(id, true),
                    new TypeReference<List<CatalogueDTO>>() {
                    },
                    COURSE_CATALOGUE_TTL,
                    NULL_TTL,
                    () -> courseCatalogueService.queryCourseCatalogues(id, true));
            course.setChapters(chapters);
        }
        if (withTeachers) {
            List<Long> teacherIds = cacheHelper.getOrLoad(
                    CourseCacheKeys.courseTeacherIds(id),
                    new TypeReference<List<Long>>() {
                    },
                    COURSE_TEACHER_TTL,
                    NULL_TTL,
                    () -> courseTeacherService.getTeacherIdOfCourse(id));
            course.setTeacherIds(teacherIds);
        }
        return course;
    }

    @Override
    public PageDTO<CoursePageVO> queryForPage(CoursePageQuery coursePageQuery) {
        //1.课程查询条件
        LambdaQueryWrapper<Course> queryWrapper =
                SqlWrapperUtils.toLambdaQueryWrapper(coursePageQuery, Course.class);
        //1.1.课程条件-更新时间
        queryWrapper.between(
                ObjectUtils.isNotEmpty(coursePageQuery.getBeginTime())
                        && ObjectUtils.isNotEmpty(coursePageQuery.getEndTime()),
                Course::getUpdateTime,
                coursePageQuery.getBeginTime(),
                coursePageQuery.getEndTime());
        //1.2.课程查询条件-名称
        queryWrapper.like(
                StringUtils.isNotEmpty(coursePageQuery.getKeyword()),
                Course::getName,
                coursePageQuery.getKeyword());
        //1.3.分页查询数据
        Page<Course> page = page(coursePageQuery.toMpPage(), queryWrapper);
        //1.4.分页数据判空
        if (CollUtils.isEmpty(page.getRecords())) {
            return PageDTO.empty(page);
        }
        //2.课程更新人id列表
        List<Long> updaterList = page
                .getRecords()
                .stream()
                .map(Course::getUpdater)
                .collect(Collectors.toList());
        //2.1查询更新人用户信息
        List<UserDTO> userDTOS = userClient.queryUserByIds(updaterList);
        //2.2.转化课程更新人id+name map
        Map<Long, String> updaterMap =
                CollUtils.isEmpty(updaterList) ?
                        new HashMap<>()
                        : userDTOS
                        .stream()
                        .collect(Collectors.toMap(UserDTO::getId, UserDTO::getName));
        //3.获取所有课程分类信息
        List<Category> list = categoryService.list();
        //3.1.转化课程分类id+name map关系
        Map<Long, String> categoryNameMap =
                CollUtils.isEmpty(list) ?
                        new HashMap<>()
                        : list.stream()
                        .collect(Collectors.toMap(Category::getId, Category::getName));
        //4.课程id列表
        List<Long> courseIdList = page
                .getRecords()
                .stream()
                .map(Course::getId)
                .collect(Collectors.toList());
        //4.1.统计每个课程报名人数map关系
        Map<Long, Integer> peoNumOfCourseMap = tradeClient.countEnrollNumOfCourse(courseIdList);
        //5.组装数据
        return PageDTO.of(page, CoursePageVO.class, (course, coursePageVO) -> {
            //5.1.拼接课程分类名称
            String categories = StringUtils.format("{}/{}/{}",
                    categoryNameMap.get(course.getFirstCateId()),
                    categoryNameMap.get(course.getSecondCateId()),
                    categoryNameMap.get(course.getThirdCateId()));
            //5.2.设置课程分类名称
            coursePageVO.setCategories(categories);
            //5.3.设置课程更新人姓名
            coursePageVO.setUpdaterName(updaterMap.get(course.getUpdater()));
            //5.4.设置课程报名人数
            coursePageVO.setSold(NumberUtils.null2Zero(peoNumOfCourseMap.get(course.getId())));
            //5.5.设置课程小节数
            coursePageVO.setSections(course.getSectionNum());
        });
    }

    /**
     * 异步发送课程完结mq
     *
     * @param finishedCourse
     */
    private void sendFinishedCourse(List<Course> finishedCourse) {
        //1.遍历发送课程完结mq
        for (Course course : finishedCourse) {
            mqHelper.sendAsync(MqConstants.Binding.COURSE_EXPIRE_OUT, course.getId());
        }
    }

    /**
     * 统计课程分类上架和已完结课程的数量
     *
     * @return
     */
    private Map<Long, Integer> countNomalCourseNumOfCategory() {
        //1.查询条件
        LambdaQueryWrapper<Course> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.in(Course::getStatus,
                Arrays.asList(CourseStatus.SHELF.getStatus(), CourseStatus.FINISHED.getStatus()));
        //2.查询数据
        List<Course> courses = baseMapper.selectList(queryWrapper);
        Map<Long, Integer> cateIdAndNumMap = new HashMap<>();
        //3.统计每个分类的课程数量
        for (Course course : courses) {
            //3.1一级分类数量
            cateIdAndNumMap.compute(course.getFirstCateId(), (k, firstCateNum) -> firstCateNum == null ? 1 : firstCateNum + 1);
            //3.2二级分类数量
            cateIdAndNumMap.compute(course.getSecondCateId(), (k, secondCateNum) -> secondCateNum == null ? 1 : secondCateNum + 1);
            //3.3三级分类数量够
            cateIdAndNumMap.compute(course.getThirdCateId(), (k, thirdCateNum) -> thirdCateNum == null ? 1 : thirdCateNum + 1);
        }
        return cateIdAndNumMap;
    }

    private void invalidateCourseCaches(Long courseId) {
        List<String> keys = new ArrayList<>(CourseCacheKeys.allOfCourse(courseId));
        keys.addAll(CourseCacheKeys.categoryAggregates());
        cacheHelper.evictAllAfterCommit(keys);
    }
}

