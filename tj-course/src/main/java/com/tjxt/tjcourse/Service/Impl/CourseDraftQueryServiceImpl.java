package com.tjxt.tjcourse.Service.Impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.BizIllegalException;
import com.tjxt.tjcommon.Exceptions.OptimisticLockConflictException;
import com.tjxt.tjcommon.Utils.*;
import com.tjxt.tjcourse.Constants.CourseConstants;
import com.tjxt.tjcourse.Constants.CourseErrorInfo;
import com.tjxt.tjcourse.Constants.CourseStatus;
import com.tjxt.tjcourse.Entity.*;
import com.tjxt.tjcourse.Mapper.*;
import com.tjxt.tjcourse.Model.Query.CourseCategoryCountRow;
import com.tjxt.tjcourse.Model.Vo.CourseBaseInfoVO;
import com.tjxt.tjcourse.Model.Vo.NameExistVO;
import com.tjxt.tjcourse.Service.CourseDraftQueryService;
import com.tjxt.tjcourse.Service.ICategoryService;
import com.tjxt.tjcourse.Service.ICourseCatalogueDraftService;
import com.tjxt.tjmicroservice.Client.LearningGrpcClient;
import com.tjxt.tjmicroservice.Client.TradeGrpcClient;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.Course.CourseDTO;
import com.tjxt.tjmicroservice.Model.Dto.Course.CoursePurchaseInfoDTO;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 草稿课程只读服务。
 *
 * <p>只依赖查询 Mapper、只读客户端和领域查询接口，不调用草稿写服务。</p>
 */
@Service
public class CourseDraftQueryServiceImpl implements CourseDraftQueryService {

    @Autowired
    private CourseDraftMapper courseDraftMapper;

    @Autowired
    private CourseDraftQueryMapper courseDraftQueryMapper;

    @Autowired
    private CourseMapper courseMapper;

    @Autowired
    private CourseContentDraftMapper courseContentDraftMapper;

    @Autowired
    private CourseContentMapper courseContentMapper;

    @Autowired
    private CourseTeacherDraftMapper courseTeacherDraftMapper;

    @Autowired
    private ICourseCatalogueDraftService courseCatalogueDraftService;

    @Autowired
    private UserGrpcClient userClient;

    @Autowired
    private ICategoryService categoryService;

    @Autowired
    private TradeGrpcClient tradeClient;

    @Autowired
    private LearningGrpcClient learningClient;

    @Override
    @Transactional(readOnly = true)
    public CourseBaseInfoVO getCourseBaseInfo(Long id, Boolean see) {
        CourseBaseInfoVO result = null;
        if (Boolean.TRUE.equals(see)) {
            Course course = courseMapper.selectById(id);
            if (course != null) {
                CoursePurchaseInfoDTO purchaseInfo = tradeClient.getPurchaseInfoOfCourse(id);
                result = BeanUtils.toBean(course, CourseBaseInfoVO.class);
                CourseContent content = courseContentMapper.selectById(id);
                result.setCoureScore(NumberUtils.div(NumberUtils.null2Zero(course.getScore()) * 1.0, 10, 2));
                result.setEnrollNum(purchaseInfo.getEnrollNum());
                result.setStudyNum(learningClient.countLearningLessonByCourse(id));
                result.setRefundNum(purchaseInfo.getRefundNum());
                result.setRealPayAmount(purchaseInfo.getRealPayAmount());
                result.setDetail(content.getCourseDetail());
                result.setIntroduce(content.getCourseIntroduce());
                result.setUsePeople(content.getUsePeople());
                result.setCataTotalNum(course.getSectionNum());
            }
        }
        if (result == null) {
            CourseDraft draft = courseDraftMapper.selectById(id);
            if (draft != null) {
                result = BeanUtils.toBean(draft, CourseBaseInfoVO.class);
                CourseContentDraft content = courseContentDraftMapper.selectById(id);
                result.setDetail(content.getCourseDetail());
                result.setIntroduce(content.getCourseIntroduce());
                result.setUsePeople(content.getUsePeople());
                result.setCataTotalNum(draft.getSectionNum());
                result.setCoureScore(0d);
                result.setEnrollNum(0);
                result.setStudyNum(0);
                result.setRefundNum(0);
                result.setRealPayAmount(0);
            }
        }
        if (result == null) {
            return new CourseBaseInfoVO();
        }

        List<Long> operatorIds = Arrays.asList(result.getCreater(), result.getUpdater()).stream()
                .distinct()
                .collect(Collectors.toList());
        List<UserDTO> users = userClient.queryUserByIds(operatorIds);
        if (CollUtils.isNotEmpty(users)) {
            Map<Long, String> names = users.stream()
                    .collect(Collectors.toMap(UserDTO::getId, UserDTO::getName));
            result.setCreaterName(names.get(result.getCreater()));
            result.setUpdaterName(names.get(result.getUpdater()));
        }

        List<Category> categories = categoryService.queryByIds(Arrays.asList(
                result.getFirstCateId(), result.getSecondCateId(), result.getThirdCateId()));
        if (CollUtils.isNotEmpty(categories)) {
            Map<Long, String> names = categories.stream()
                    .collect(Collectors.toMap(Category::getId, Category::getName));
            result.setCateNames(StringUtils.format("{}/{}/{}",
                    names.get(result.getFirstCateId()),
                    names.get(result.getSecondCateId()),
                    names.get(result.getThirdCateId())));
        }
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public Integer getDraftVersion(Long id) {
        CourseDraft draft = courseDraftMapper.selectOne(Wrappers.lambdaQuery(CourseDraft.class)
                .select(CourseDraft::getVersion)
                .eq(CourseDraft::getId, id));
        if (draft == null) {
            throw new OptimisticLockConflictException();
        }
        return draft.getVersion();
    }

    @Override
    @Transactional(readOnly = true)
    public void checkBeforeUpShelf(Long id) {
        CourseDraft draft = courseDraftMapper.selectById(id);
        Course course = courseMapper.selectById(id);
        if (draft == null && course != null) {
            throw new BizIllegalException(CourseErrorInfo.Msg.COURSE_UP_SHELF_AREADY);
        }
        if (draft == null) {
            throw new BizIllegalException(CourseErrorInfo.Msg.COURSE_UP_SHELF_NOT_FOUND_COURSE);
        }
        if (draft.getStep() != CourseConstants.CourseStep.TEACHER) {
            throw new BizIllegalException(CourseErrorInfo.Msg.COURSE_UP_SHELF_INFO_INCOMPLETE);
        }
        if (course != null && !Objects.equals(course.getStatus(), CourseStatus.DOWN_SHELF.getStatus())) {
            throw new BizIllegalException(CourseErrorInfo.Msg.COURSE_UP_SHELF_STATE_WRONG);
        }
        if (draft.getPurchaseEndTime().isBefore(DateUtils.now())) {
            throw new BizIllegalException(CourseErrorInfo.Msg.COURSE_UP_SHELF_PURCHASE_ILLEGAL);
        }
        if (course == null && courseMapper.countSameName(draft.getName()) > 0) {
            throw new BadRequestException(CourseErrorInfo.Msg.COURSE_SAVE_NAME_EXISTS);
        }
        courseCatalogueDraftService.checkCataInfoImplated(id);
    }

    @Override
    @Transactional(readOnly = true)
    public NameExistVO checkName(String name, Long id) {
        return new NameExistVO(courseDraftQueryMapper.countByName(name, id) > 0);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, Integer> countCourseNumOfCategory() {
        return courseDraftQueryMapper.countCourseNumOfCategory().stream()
                .collect(Collectors.toMap(
                        CourseCategoryCountRow::getCategoryId,
                        CourseCategoryCountRow::getCourseCount));
    }

    @Override
    @Transactional(readOnly = true)
    public CourseDTO getCourseDTOById(Long id) {
        CourseDraft draft = courseDraftMapper.selectById(id);
        if (draft == null) {
            return new CourseDTO();
        }
        LambdaQueryWrapper<CourseTeacherDraft> query = Wrappers.lambdaQuery(CourseTeacherDraft.class)
                .eq(CourseTeacherDraft::getCourseId, id)
                .orderBy(true, false, CourseTeacherDraft::getCIndex)
                .last(true, "limit 1");
        CourseTeacherDraft teacher = courseTeacherDraftMapper.selectOne(query);
        CourseDTO result = BeanUtils.toBean(draft, CourseDTO.class);
        result.setCategoryIdLv1(draft.getFirstCateId());
        result.setCategoryIdLv2(draft.getSecondCateId());
        result.setCategoryIdLv3(draft.getThirdCateId());
        result.setDuration(draft.getMediaDuration());
        result.setSections(draft.getSectionNum());
        result.setTeacher(teacher == null ? 0L : teacher.getTeacherId());
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Long> queryExists(List<Long> idList) {
        List<CourseDraft> drafts = courseDraftMapper.selectBatchIds(idList);
        if (CollUtils.isEmpty(drafts)) {
            return null;
        }
        return drafts.stream().map(CourseDraft::getId).collect(Collectors.toList());
    }
}
