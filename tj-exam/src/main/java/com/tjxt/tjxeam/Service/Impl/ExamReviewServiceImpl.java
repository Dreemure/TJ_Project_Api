package com.tjxt.tjxeam.Service.Impl;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tjxt.messageapi.Client.MessageGrpcClient;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.DbException;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.AssertUtils;
import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.NumberUtils;
import com.tjxt.tjcommon.Utils.StringUtils;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Client.AigcGrpcClient;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import com.tjxt.tjmicroservice.Constants.InboxJumpType;
import com.tjxt.tjmicroservice.Constants.InboxNoticeType;
import com.tjxt.tjmicroservice.Model.Dto.Aigc.SubjectiveGradeItemDTO;
import com.tjxt.tjmicroservice.Model.Dto.Aigc.SubjectiveGradeSuggestionDTO;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import com.tjxt.tjxeam.Constats.ExamConstants;
import com.tjxt.tjxeam.Constats.ExamErrorInfo;
import com.tjxt.tjxeam.Constats.QuestionType;
import com.tjxt.tjxeam.Entity.ExamRecord;
import com.tjxt.tjxeam.Entity.ExamRecordDetail;
import com.tjxt.tjxeam.Model.Dto.ExamReviewItemDTO;
import com.tjxt.tjxeam.Model.Dto.ExamReviewSubmitDTO;
import com.tjxt.tjxeam.Model.Query.ExamReviewPageQuery;
import com.tjxt.tjxeam.Model.Vo.ExamAiSuggestionVO;
import com.tjxt.tjxeam.Model.Vo.ExamRecordDetailItemVO;
import com.tjxt.tjxeam.Model.Vo.ExamResultVO;
import com.tjxt.tjxeam.Model.Vo.ExamReviewDetailVO;
import com.tjxt.tjxeam.Model.Vo.ExamReviewRecordVO;
import com.tjxt.tjxeam.Service.IExamRecordDetailService;
import com.tjxt.tjxeam.Service.IExamRecordService;
import com.tjxt.tjxeam.Service.IExamReviewService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 教师端主观题人工批阅实现（单人批阅最小可用版 + 站内信通知 + AI 辅助建议分）。
 *
 * <p><b>权限口径说明</b>：当前统一由方法级 {@code exam:review} 权限点控制（授给超管/教师/课程管理员）。
 * 生产环境如需细化为「教师仅可批阅本人授课课程的试卷」，可在查详情、提交批阅、获取 AI 建议分时
 * 调 {@code CourseGrpcClient.getCourseInfoById(record.getCourseId(), false, true)} 校验授课教师列表，
 * 学习项目暂不做课程归属隔离。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExamReviewServiceImpl implements IExamReviewService {

    private static final int MAX_COMMENT_LENGTH = 500;
    private static final List<Integer> REVIEWABLE_STATUSES = List.of(
            ExamConstants.RECORD_STATUS_PENDING_REVIEW,
            ExamConstants.RECORD_STATUS_REVIEWED);

    private final IExamRecordService examRecordService;
    private final IExamRecordDetailService recordDetailService;
    private final UserGrpcClient userGrpcClient;
    private final MessageGrpcClient messageGrpcClient;
    private final AigcGrpcClient aigcGrpcClient;

    @Override
    public PageDTO<ExamReviewRecordVO> queryReviewPage(ExamReviewPageQuery query) {
        Integer status = query.getStatus();
        if (status != null && !REVIEWABLE_STATUSES.contains(status)) {
            throw new BadRequestException("批阅状态筛选仅支持 2（待批阅）或 3（已批阅）");
        }
        // 待批阅队列默认按交卷时间升序（先交先批）；已批阅/全部默认按交卷时间倒序（最近提交在前）
        boolean asc = Integer.valueOf(ExamConstants.RECORD_STATUS_PENDING_REVIEW).equals(status);
        Page<ExamRecord> page = examRecordService.lambdaQuery()
                .isNotNull(ExamRecord::getCommitTime)
                .eq(query.getCourseId() != null, ExamRecord::getCourseId, query.getCourseId())
                .eq(query.getSectionId() != null, ExamRecord::getSectionId, query.getSectionId())
                .eq(status != null, ExamRecord::getStatus, status)
                .in(status == null, ExamRecord::getStatus, REVIEWABLE_STATUSES)
                .page(query.toMpPage("commit_time", asc));

        List<ExamRecord> records = page.getRecords();
        if (CollUtils.isEmpty(records)) {
            return PageDTO.empty(page);
        }

        List<Long> recordIds = records.stream().map(ExamRecord::getId).toList();
        Map<Long, Integer> subjectiveCountMap = countSubjectiveByRecordIds(recordIds);
        Set<Long> userIds = records.stream()
                .map(ExamRecord::getUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> userNameMap = queryUserNames(userIds);

        List<ExamReviewRecordVO> vos = new ArrayList<>(records.size());
        for (ExamRecord record : records) {
            ExamReviewRecordVO vo = BeanUtils.copyBean(record, ExamReviewRecordVO.class);
            vo.setUserName(userNameMap.get(record.getUserId()));
            vo.setSubjectiveCount(subjectiveCountMap.getOrDefault(record.getId(), 0));
            vos.add(vo);
        }
        return PageDTO.of(page, vos);
    }

    @Override
    public ExamReviewDetailVO queryReviewDetail(Long recordId) {
        ExamRecord record = examRecordService.getById(recordId);
        AssertUtils.isNotNull(record, ExamErrorInfo.EXAM_RECORD_NOT_EXISTS);
        if (record.getCommitTime() == null) {
            throw new BadRequestException(ExamErrorInfo.EXAM_RECORD_UNCOMMITTED);
        }

        List<ExamRecordDetail> details = queryOrderedDetails(recordId);
        ExamReviewDetailVO vo = BeanUtils.copyBean(record, ExamReviewDetailVO.class);
        if (record.getUserId() != null) {
            vo.setUserName(queryUserNames(Collections.singleton(record.getUserId())).get(record.getUserId()));
        }
        vo.setDetails(BeanUtils.copyList(details, ExamRecordDetailItemVO.class));
        return vo;
    }

    @Override
    @Transactional
    public ExamResultVO submitReview(Long recordId, ExamReviewSubmitDTO submitDTO) {
        Long reviewerId = currentUserId();

        // 1.校验记录存在、已交卷且处于「待批阅」状态
        ExamRecord record = examRecordService.getById(recordId);
        AssertUtils.isNotNull(record, ExamErrorInfo.EXAM_RECORD_NOT_EXISTS);
        if (record.getCommitTime() == null) {
            throw new BadRequestException(ExamErrorInfo.EXAM_RECORD_UNCOMMITTED);
        }
        if (!Objects.equals(record.getStatus(), ExamConstants.RECORD_STATUS_PENDING_REVIEW)) {
            throw new BadRequestException(ExamErrorInfo.EXAM_RECORD_NOT_PENDING_REVIEW);
        }

        // 2.加载本卷全部明细，分离主观题与客观题
        List<ExamRecordDetail> allDetails = queryOrderedDetails(recordId);
        Map<Long, ExamRecordDetail> subjectiveMap = new LinkedHashMap<>();
        int objectiveScore = 0;
        int detailMaxScoreSum = 0;
        for (ExamRecordDetail detail : allDetails) {
            detailMaxScoreSum += NumberUtils.null2Zero(detail.getMaxScore());
            if (QuestionType.of(detail.getQuestionType()) == QuestionType.SUBJECTIVE) {
                subjectiveMap.put(detail.getId(), detail);
            } else {
                objectiveScore += NumberUtils.null2Zero(detail.getScore());
            }
        }
        if (subjectiveMap.isEmpty()) {
            throw new BadRequestException(ExamErrorInfo.NO_SUBJECTIVE_QUESTIONS);
        }

        // 3.校验提交列表：无重复、全属于本卷主观题、得分在 [0, maxScore] 之间、覆盖全部主观题
        List<ExamReviewItemDTO> items = submitDTO == null ? null : submitDTO.getItems();
        if (CollUtils.isEmpty(items)) {
            throw new BadRequestException(ExamErrorInfo.REVIEW_DETAILS_REQUIRED);
        }
        Set<Long> seenIds = new HashSet<>(items.size());
        Map<Long, ExamReviewItemDTO> itemByDetailId = new LinkedHashMap<>(items.size());
        int subjectiveScore = 0;
        for (ExamReviewItemDTO item : items) {
            if (item == null || item.getDetailId() == null || item.getScore() == null) {
                throw new BadRequestException(ExamErrorInfo.REVIEW_DETAILS_REQUIRED);
            }
            if (!seenIds.add(item.getDetailId())) {
                throw new BadRequestException(ExamErrorInfo.REVIEW_DUPLICATE_DETAIL);
            }
            ExamRecordDetail target = subjectiveMap.get(item.getDetailId());
            if (target == null) {
                throw new BadRequestException(ExamErrorInfo.REVIEW_DETAIL_NOT_SUBJECTIVE);
            }
            int maxScore = NumberUtils.null2Zero(target.getMaxScore());
            if (item.getScore() < 0 || item.getScore() > maxScore) {
                throw new BadRequestException(ExamErrorInfo.REVIEW_SCORE_OUT_OF_RANGE);
            }
            subjectiveScore += item.getScore();
            itemByDetailId.put(item.getDetailId(), item);
        }
        if (seenIds.size() != subjectiveMap.size()) {
            throw new BadRequestException(ExamErrorInfo.REVIEW_INCOMPLETE);
        }

        // 4.重算总分与是否通过，先以 CAS 条件更新抢占批阅权（防两名老师同时批阅同一份卷子）
        int finalScore = objectiveScore + subjectiveScore;
        int totalScore = NumberUtils.null2Zero(record.getTotalScore());
        if (totalScore <= 0 && detailMaxScoreSum > 0) {
            totalScore = detailMaxScoreSum;
        }
        boolean passed = ExamRecordServiceImpl.isPassed(finalScore, totalScore);
        LocalDateTime reviewTime = LocalDateTime.now();

        boolean claimed = examRecordService.lambdaUpdate()
                .eq(ExamRecord::getId, recordId)
                .eq(ExamRecord::getStatus, ExamConstants.RECORD_STATUS_PENDING_REVIEW)
                .set(ExamRecord::getScore, finalScore)
                .set(ExamRecord::getTotalScore, totalScore)
                .set(ExamRecord::getPassed, passed)
                .set(ExamRecord::getStatus, ExamConstants.RECORD_STATUS_REVIEWED)
                .set(ExamRecord::getReviewerId, reviewerId)
                .set(ExamRecord::getReviewTime, reviewTime)
                .set(ExamRecord::getUpdateTime, reviewTime)
                .update();
        if (!claimed) {
            throw new BadRequestException(ExamErrorInfo.EXAM_RECORD_NOT_PENDING_REVIEW);
        }

        // 5.同事务回写每道主观题的得分、评语和及格标记（得分率 >= 60% 记 isCorrect=true）
        for (Map.Entry<Long, ExamReviewItemDTO> entry : itemByDetailId.entrySet()) {
            ExamRecordDetail detail = subjectiveMap.get(entry.getKey());
            ExamReviewItemDTO item = entry.getValue();
            int maxScore = NumberUtils.null2Zero(detail.getMaxScore());
            boolean itemPassed = ExamRecordServiceImpl.isPassed(item.getScore(), maxScore);
            String comment = normalizeComment(item.getComment());
            boolean detailUpdated = recordDetailService.lambdaUpdate()
                    .eq(ExamRecordDetail::getId, detail.getId())
                    .eq(ExamRecordDetail::getRecordId, recordId)
                    .set(ExamRecordDetail::getScore, item.getScore())
                    .set(ExamRecordDetail::getIsCorrect, itemPassed)
                    .set(ExamRecordDetail::getReviewComment, comment)
                    .update();
            if (!detailUpdated) {
                throw new DbException("更新主观题批阅明细失败");
            }
        }

        // 6.事务提交后再发站内通知（best-effort）：
        //   - 若事务回滚，不会给学员发出虚假的"已批阅"通知；
        //   - 消息服务抖动不会拖慢或回滚主流程。
        final Long studentId = record.getUserId();
        final Long courseId = record.getCourseId();
        final String examName = record.getExamName();
        final int notifyScore = finalScore;
        final int notifyTotalScore = totalScore;
        final boolean notifyPassed = passed;
        runAfterCommit(() -> notifyStudentReviewed(
                studentId, recordId, courseId, examName, notifyScore, notifyTotalScore, notifyPassed));

        return new ExamResultVO()
                .setScore(finalScore)
                .setTotalScore(totalScore)
                .setPassed(passed)
                .setStatus(ExamConstants.RECORD_STATUS_REVIEWED)
                .setPendingSubjectiveCount(0);
    }

    @Override
    public List<ExamAiSuggestionVO> suggestSubjectiveGrades(Long recordId) {
        Long reviewerId = currentUserId();
        ExamRecord record = examRecordService.getById(recordId);
        AssertUtils.isNotNull(record, ExamErrorInfo.EXAM_RECORD_NOT_EXISTS);
        if (record.getCommitTime() == null) {
            throw new BadRequestException(ExamErrorInfo.EXAM_RECORD_UNCOMMITTED);
        }
        if (!Objects.equals(record.getStatus(), ExamConstants.RECORD_STATUS_PENDING_REVIEW)) {
            throw new BadRequestException(ExamErrorInfo.EXAM_RECORD_NOT_PENDING_REVIEW);
        }

        List<ExamRecordDetail> subjectiveDetails = queryOrderedDetails(recordId).stream()
                .filter(d -> QuestionType.of(d.getQuestionType()) == QuestionType.SUBJECTIVE)
                .toList();
        if (subjectiveDetails.isEmpty()) {
            throw new BadRequestException(ExamErrorInfo.NO_SUBJECTIVE_QUESTIONS);
        }

        List<SubjectiveGradeItemDTO> requestItems = subjectiveDetails.stream()
                .map(d -> new SubjectiveGradeItemDTO()
                        .setDetailId(d.getId())
                        .setQuestionName(d.getQuestionName())
                        .setReferenceAnswer(d.getCorrectAnswer())
                        .setAnalysis(d.getAnalysis())
                        .setStudentAnswer(d.getAnswer())
                        .setMaxScore(NumberUtils.null2Zero(d.getMaxScore())))
                .toList();

        List<SubjectiveGradeSuggestionDTO> suggestions =
                aigcGrpcClient.gradeSubjectiveQuestions(reviewerId, requestItems);
        Map<Long, SubjectiveGradeSuggestionDTO> suggestionMap = CollUtils.isEmpty(suggestions)
                ? Collections.emptyMap()
                : suggestions.stream()
                .filter(s -> s != null && s.getDetailId() != null)
                .collect(Collectors.toMap(SubjectiveGradeSuggestionDTO::getDetailId, Function.identity(), (a, b) -> b));

        List<ExamAiSuggestionVO> result = new ArrayList<>(subjectiveDetails.size());
        for (ExamRecordDetail detail : subjectiveDetails) {
            int maxScore = NumberUtils.null2Zero(detail.getMaxScore());
            SubjectiveGradeSuggestionDTO suggestion = suggestionMap.get(detail.getId());
            int rawScore = suggestion == null || suggestion.getSuggestedScore() == null
                    ? 0 : suggestion.getSuggestedScore();
            int clampedScore = Math.max(0, Math.min(maxScore, rawScore));
            String comment = suggestion == null || StringUtils.isBlank(suggestion.getSuggestedComment())
                    ? "AI 未返回该题建议，请人工打分"
                    : normalizeComment(suggestion.getSuggestedComment());
            result.add(new ExamAiSuggestionVO()
                    .setDetailId(detail.getId())
                    .setQuestionId(detail.getQuestionId())
                    .setMaxScore(maxScore)
                    .setSuggestedScore(clampedScore)
                    .setSuggestedComment(comment));
        }
        return result;
    }

    private List<ExamRecordDetail> queryOrderedDetails(Long recordId) {
        return recordDetailService.lambdaQuery()
                .eq(ExamRecordDetail::getRecordId, recordId)
                .orderByAsc(ExamRecordDetail::getId)
                .list();
    }

    private Map<Long, Integer> countSubjectiveByRecordIds(List<Long> recordIds) {
        if (CollUtils.isEmpty(recordIds)) {
            return Collections.emptyMap();
        }
        List<ExamRecordDetail> details = recordDetailService.lambdaQuery()
                .in(ExamRecordDetail::getRecordId, recordIds)
                .eq(ExamRecordDetail::getQuestionType, QuestionType.SUBJECTIVE.getValue())
                .select(ExamRecordDetail::getRecordId)
                .list();
        Map<Long, Integer> counts = new HashMap<>(recordIds.size());
        for (ExamRecordDetail detail : details) {
            if (detail.getRecordId() != null) {
                counts.merge(detail.getRecordId(), 1, Integer::sum);
            }
        }
        return counts;
    }

    private Map<Long, String> queryUserNames(Set<Long> userIds) {
        if (CollUtils.isEmpty(userIds)) {
            return Collections.emptyMap();
        }
        try {
            List<UserDTO> users = userGrpcClient.queryUserByIds(userIds);
            if (CollUtils.isEmpty(users)) {
                return Collections.emptyMap();
            }
            Map<Long, String> map = new HashMap<>(users.size());
            for (UserDTO user : users) {
                if (user != null && user.getId() != null && StringUtils.isNotBlank(user.getName())) {
                    map.put(user.getId(), user.getName());
                }
            }
            return map;
        } catch (Exception e) {
            log.warn("批量查询学员姓名失败（降级为 null，不阻断批阅列表）：userIds={}", userIds, e);
            return Collections.emptyMap();
        }
    }

    private void notifyStudentReviewed(Long studentId, Long recordId, Long courseId,
                                       String examName, int score, int totalScore, boolean passed) {
        try {
            if (studentId == null || studentId <= 0) {
                return;
            }
            String displayName = StringUtils.isBlank(examName) ? "本次测验" : "《" + examName + "》";
            String passText = passed ? "已通过" : "未通过";
            String content = String.format("你的%s主观题已批阅完成，最终得分 %d/%d（%s），点击查看详情",
                    displayName, score, totalScore, passText);
            String bizExt = courseId != null && courseId > 0 ? String.valueOf(courseId) : null;
            messageGrpcClient.createInboxNoticeAsync(
                    studentId,
                    InboxNoticeType.SYSTEM,
                    "主观题已批阅完成",
                    content,
                    recordId,
                    InboxJumpType.EXAM,
                    bizExt);
        } catch (Exception e) {
            log.warn("投递主观题批阅完成通知失败（不影响批阅结果）：studentId={}, recordId={}",
                    studentId, recordId, e);
        }
    }

    private static void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    private static Long currentUserId() {
        Long userId = UserContext.getUser();
        AssertUtils.isNotNull(userId, ExamErrorInfo.USER_NOT_LOGIN);
        return userId;
    }

    private static String normalizeComment(String comment) {
        if (comment == null) {
            return null;
        }
        String trimmed = comment.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > MAX_COMMENT_LENGTH ? trimmed.substring(0, MAX_COMMENT_LENGTH) : trimmed;
    }
}
