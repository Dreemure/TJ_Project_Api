package com.tjxt.tjxeam.Service.Impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.DbException;
import com.tjxt.tjcommon.Exceptions.ForbiddenException;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.AssertUtils;
import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.NumberUtils;
import com.tjxt.tjcommon.Utils.StringUtils;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Client.CourseGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.Course.CataSimpleInfoDTO;
import com.tjxt.tjmicroservice.Model.Dto.Course.CourseSimpleInfoDTO;
import com.tjxt.tjmicroservice.Model.Dto.Course.SectionInfoDTO;
import com.tjxt.tjxeam.Constats.ExamConstants;
import com.tjxt.tjxeam.Constats.ExamErrorInfo;
import com.tjxt.tjxeam.Constats.QuestionType;
import com.tjxt.tjxeam.Entity.ExamRecord;
import com.tjxt.tjxeam.Entity.ExamRecordDetail;
import com.tjxt.tjxeam.Entity.Question;
import com.tjxt.tjxeam.Entity.QuestionBiz;
import com.tjxt.tjxeam.Entity.QuestionDetail;
import com.tjxt.tjxeam.Mapper.ExamRecordMapper;
import com.tjxt.tjxeam.Model.Dto.ExamDetailFormDTO;
import com.tjxt.tjxeam.Model.Dto.ExamFormDTO;
import com.tjxt.tjxeam.Model.Dto.ExamSubmitDTO;
import com.tjxt.tjxeam.Model.Query.ExamRecordPageQuery;
import com.tjxt.tjxeam.Model.Vo.ExamOptionVO;
import com.tjxt.tjxeam.Model.Vo.ExamQuestionVO;
import com.tjxt.tjxeam.Model.Vo.ExamRecordDetailItemVO;
import com.tjxt.tjxeam.Model.Vo.ExamRecordDetailVO;
import com.tjxt.tjxeam.Model.Vo.ExamRecordVO;
import com.tjxt.tjxeam.Model.Vo.ExamResultVO;
import com.tjxt.tjxeam.Model.Vo.ExamVO;
import com.tjxt.tjxeam.Service.IExamRecordDetailService;
import com.tjxt.tjxeam.Service.IExamRecordService;
import com.tjxt.tjxeam.Service.IQuestionBizService;
import com.tjxt.tjxeam.Service.IQuestionDetailService;
import com.tjxt.tjxeam.Service.IQuestionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 考试与练习记录的组卷、提交和判分。
 * <p>客观题全对得分，多选忽略顺序；判断题兼容 1/true；主观题不自动给分，交卷后进入「待批阅」状态（{@code passed = null}），
 * 由老师人工批阅后重算最终总分与是否通过。</p>
 * <p>总分包含主观题，零总分不通过；通过率按常量中的百分比计算。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExamRecordServiceImpl extends ServiceImpl<ExamRecordMapper, ExamRecord> implements IExamRecordService {

    private final IQuestionBizService bizService;
    private final IQuestionService questionService;
    private final IQuestionDetailService questionDetailService;
    private final IExamRecordDetailService recordDetailService;
    private final CourseGrpcClient courseClient;

    @Override
    @Transactional
    public ExamVO getExam(ExamFormDTO form) {
        Long userId = currentUserId();
        Long sectionId = form.getSectionId();
        // sectionId 是定位题目的唯一入口。契约上它是可选的（DTO 不加 @NotNull），但不传时直接报错，
        // 而不是静默返回空题目列表 —— 空列表会让「前端漏传参数」和「小节真的没配题」长得一模一样。
        if (sectionId == null) {
            throw new BadRequestException(ExamErrorInfo.SECTION_ID_REQUIRED);
        }

        // 1.题目：按 question_biz 的关联顺序出题（老师调整关联顺序即可调整出题顺序）
        List<Long> questionIds = querySectionQuestionIds(sectionId);
        List<ExamQuestionVO> questions = buildQuestions(questionIds);

        // 2.没有可答的题（小节没配题，或题目脏数据全被跳过）就不建记录：
        //    这种记录 commit_time 永远是空的、永远交不了卷，只会把 exam_record 撑大；
        //    前端本来就有「暂无练习题目」的空状态，examId 为 null 即可。
        if (CollUtils.isEmpty(questions)) {
            return new ExamVO().setQuestions(CollUtils.emptyList());
        }

        // 3.本次作答的记录：能复用就复用，见 findUncommittedRecord 的注释
        int examType = resolveExamType(form);
        ExamRecord record = findUncommittedRecord(userId, sectionId, examType);
        if (record == null) {
            record = createRecord(userId, form, examType);
            try {
                save(record);
            } catch (DuplicateKeyException e) {
                // 并发竞态：两个请求同时走到这里，"先查"都查不到、都去 insert，后一条会被
                // 唯一索引 uk_active_record 挡下（未交卷记录的生成列 active_flag 恒为 0，
                // 所以同一 user + section + examType 只允许存在一条 commit_time 为空的记录；
                // 已交卷的行 active_flag 为 NULL，NULL 在唯一索引里互不相等，因此不受限制）。
                //
                // 为什么有 DB 约束还要 catch：唯一索引只保证"数据不会脏"，不保证"调用方能拿到那条记录"。
                // 约束生效的方式就是让其中一个请求报错，而"别人刚建好、我复用他那条"正是本方法的既有语义
                // （复用而不是报错），所以这里把异常翻译成一次回查，前端不该看到这个内部竞态。
                //
                // 为什么回查要用 FOR UPDATE（currentRead=true）：MySQL 默认 RR 隔离级别下，
                // 事务内的普通 SELECT 走的是本事务开始时的快照（本方法开头的取题查询已经建立了快照），
                // 而对方那条记录是在我们这条 insert 被阻塞期间才提交的，普通 SELECT 根本看不见它。
                // FOR UPDATE 是"当前读"，读的是最新已提交版本，才能拿到那条冲突行。
                // 这一步的锁会持续到本事务提交，但本方法之后只剩返回，锁的持有时间极短。
                log.info("并发创建未交卷记录命中唯一索引，改为复用已存在的那条：userId={}, sectionId={}, examType={}",
                        userId, sectionId, examType);
                record = findUncommittedRecord(userId, sectionId, examType, true);
                if (record == null) {
                    // 理论上不可达：唯一索引冲突说明一定存在那条未交卷记录。
                    // 真出现了说明索引与查询条件不一致（例如约束被人工删除），此时不能静默返回 null，
                    // 否则调用方拿不到 examId 却以为一切正常，所以把原异常抛出去。
                    throw e;
                }
            }
        }
        return new ExamVO().setExamId(record.getId()).setQuestions(questions);
    }

    @Override
    @Transactional
    public ExamResultVO submitExam(ExamSubmitDTO submitDTO) {
        Long userId = currentUserId();

        // 1.记录必须存在、属于当前用户、且还没交过卷
        ExamRecord record = getById(submitDTO.getId());
        AssertUtils.isNotNull(record, ExamErrorInfo.EXAM_RECORD_NOT_EXISTS);
        if (!Objects.equals(record.getUserId(), userId)) {
            // id 是自增的，不校验归属等于允许给别人交卷、改别人的成绩单
            throw new ForbiddenException(ExamErrorInfo.NOT_YOUR_EXAM_RECORD);
        }
        if (record.getCommitTime() != null) {
            // 重复交卷直接拒绝而不是覆盖：覆盖等于允许「考到及格为止」，成绩就失去意义了
            throw new BadRequestException(ExamErrorInfo.EXAM_RECORD_COMMITTED);
        }

        // 2.试卷以小节当前配置的题目为准重算，而不是以提交上来的题目为准：
        //    否则只提交一道题的答案也能拿满分，批阅明细还会缺题
        List<Long> questionIds = querySectionQuestionIds(record.getSectionId());
        Map<Long, Question> questionMap = loadQuestionMap(questionIds);
        Map<Long, QuestionDetail> detailMap = loadDetailMap(questionIds);
        Map<Long, String> answerMap = toAnswerMap(submitDTO.getExamDetails());

        // 3.逐题判分并组装明细（未作答的题也会落一行 0 分记录，批阅详情才能完整回显整张卷子）
        LocalDateTime commitTime = LocalDateTime.now();
        List<ExamRecordDetail> details = new ArrayList<>(questionIds.size());
        int score = 0;
        int totalScore = 0;
        int subjectiveCount = 0;
        for (Long questionId : questionIds) {
            Question question = questionMap.get(questionId);
            QuestionDetail detail = detailMap.get(questionId);
            if (question == null || detail == null) {
                log.warn("题目数据不完整，判分时已跳过：recordId={}, questionId={}", record.getId(), questionId);
                continue;
            }
            int questionScore = NumberUtils.null2Zero(question.getScore());
            String userAnswer = answerMap.getOrDefault(questionId, "");
            // 题型取题库里的 question.type，不用前端回传的 questionType：
            // 判分依据一旦能被请求体影响，等于把判分权交给了客户端
            QuestionType questionType = QuestionType.of(question.getType());
            boolean isSubjective = questionType == QuestionType.SUBJECTIVE;
            Boolean isCorrect;
            int gotScore;
            if (isSubjective) {
                // 主观题不自动判分，也不提前判错：isCorrect 置 null 表示待老师人工批阅，得分暂记 0
                subjectiveCount++;
                isCorrect = null;
                gotScore = 0;
            } else {
                boolean correct = isCorrect(questionType, userAnswer, detail.getAnswer());
                isCorrect = correct;
                gotScore = correct ? questionScore : 0;
            }
            score += gotScore;
            totalScore += questionScore;
            details.add(new ExamRecordDetail()
                    .setRecordId(record.getId())
                    .setQuestionId(questionId)
                    .setQuestionName(question.getName())
                    .setQuestionType(question.getType())
                    // 题干/选项/正确答案/解析/满分全部存快照：题库事后被改被删，历史成绩单也不会跟着变
                    .setOptions(detail.getOptions())
                    .setAnswer(userAnswer)
                    .setCorrectAnswer(detail.getAnswer())
                    .setAnalysis(detail.getAnalysis())
                    .setScore(gotScore)
                    .setMaxScore(questionScore)
                    .setIsCorrect(isCorrect)
                    .setCreateTime(commitTime));
        }

        // 4.先抢占交卷资格。只有一方能更新未交卷记录，失败方不能删除或覆盖明细。
        //   含主观题时进入「待批阅」且 passed 置 null（未定），避免主观题占比高时学员被直接误判不及格；
        //   纯客观题直接「已出分」并当场计算是否通过。
        boolean hasSubjective = subjectiveCount > 0;
        int recordStatus = hasSubjective
                ? ExamConstants.RECORD_STATUS_PENDING_REVIEW
                : ExamConstants.RECORD_STATUS_GRADED;
        Boolean passed = hasSubjective ? null : isPassed(score, totalScore);
        boolean committed = lambdaUpdate()
                .eq(ExamRecord::getId, record.getId())
                .eq(ExamRecord::getUserId, userId)
                .isNull(ExamRecord::getCommitTime)
                .set(ExamRecord::getScore, score)
                .set(ExamRecord::getTotalScore, totalScore)
                .set(ExamRecord::getPassed, passed)
                .set(ExamRecord::getStatus, recordStatus)
                .set(ExamRecord::getDuration, calcDuration(record.getCreateTime(), commitTime))
                .set(ExamRecord::getCommitTime, commitTime)
                .set(ExamRecord::getUpdateTime, commitTime)
                .update();
        if (!committed) {
            throw new BadRequestException(ExamErrorInfo.EXAM_RECORD_COMMITTED);
        }

        // 5.交卷状态和明细在同一事务保存，明细写入异常会回滚交卷状态。
        recordDetailService.remove(new LambdaQueryWrapper<ExamRecordDetail>()
                .eq(ExamRecordDetail::getRecordId, record.getId()));
        if (CollUtils.isNotEmpty(details) && !recordDetailService.saveBatch(details)) {
            throw new DbException("保存考试作答明细失败");
        }
        return new ExamResultVO()
                .setScore(score)
                .setTotalScore(totalScore)
                .setPassed(passed)
                .setStatus(recordStatus)
                .setPendingSubjectiveCount(subjectiveCount);
    }

    @Override
    public PageDTO<ExamRecordVO> queryMyExamPage(ExamRecordPageQuery query) {
        Long userId = currentUserId();
        // 只查已交卷的记录：未交卷的作答还在进行中，出现在「我的考试」里会让学员以为已经考完了；
        // 按交卷时间倒序，最近考的排最前面
        Page<ExamRecord> page = lambdaQuery()
                .eq(ExamRecord::getUserId, userId)
                .isNotNull(ExamRecord::getCommitTime)
                .page(query.toMpPage("commit_time", false));
        // 字段名与 ExamRecord 一一对应，直接整表拷贝，不逐字段赋值
        return PageDTO.of(page, ExamRecordVO.class);
    }

    @Override
    public ExamRecordDetailVO queryExamRecordDetail(Long id) {
        Long userId = currentUserId();
        ExamRecord record = getById(id);
        AssertUtils.isNotNull(record, ExamErrorInfo.EXAM_RECORD_NOT_EXISTS);
        // 只能看自己的记录：id 是自增的，不校验归属等于把别人的成绩单公开
        if (!Objects.equals(record.getUserId(), userId)) {
            throw new ForbiddenException(ExamErrorInfo.NOT_YOUR_EXAM_RECORD);
        }

        ExamRecordDetailVO vo = BeanUtils.copyBean(record, ExamRecordDetailVO.class);
        List<ExamRecordDetail> details = recordDetailService.lambdaQuery()
                .eq(ExamRecordDetail::getRecordId, id)
                // 按主键升序 = 交卷时的落库顺序 = 试卷顺序，前端答题卡编号才对得上
                .orderByAsc(ExamRecordDetail::getId)
                .list();
        // 未交卷的记录还没有明细，这里返回空数组而不是报错：前端不必为「作答中」单独写分支
        vo.setDetails(BeanUtils.copyList(details, ExamRecordDetailItemVO.class));
        return vo;
    }

    /**
     * 当前登录用户id。
     * <p>网关透传的 user-info 由 {@code UserContextFilter} 解析后写入 UserContext，
     * 所有「我的xx」接口一律从这里取，不接收前端传入的 userId。</p>
     */
    private static Long currentUserId() {
        Long userId = UserContext.getUser();
        AssertUtils.isNotNull(userId, ExamErrorInfo.USER_NOT_LOGIN);
        return userId;
    }

    /**
     * 记录类型：不传按练习处理（老前端只传 sectionId 时就是练习场景）。
     */
    private static int resolveExamType(ExamFormDTO form) {
        return form.getType() == null ? ExamConstants.EXAM_TYPE_PRACTICE : form.getType();
    }

    /**
     * 复用同一用户、小节、类型下的未交卷记录。
     * <p>并发插入由 uk_active_record 兜底，冲突后查询已有记录；取最新记录避免多条结果异常。
     */
    private ExamRecord findUncommittedRecord(Long userId, Long sectionId, int examType) {
        return findUncommittedRecord(userId, sectionId, examType, false);
    }

    /**
     * @param currentRead true 时用 {@code FOR UPDATE} 做「当前读」，用于 {@code getExam} 捕获唯一索引冲突后的回查
     *                    （RR 隔离级别下普通 SELECT 走事务快照，看不见并发事务刚提交的记录）；
     *                    false 时是普通的快照读，与改造前的查询完全一致。
     */
    private ExamRecord findUncommittedRecord(Long userId, Long sectionId, int examType, boolean currentRead) {
        return lambdaQuery()
                .eq(ExamRecord::getUserId, userId)
                .eq(ExamRecord::getSectionId, sectionId)
                .eq(ExamRecord::getExamType, examType)
                .isNull(ExamRecord::getCommitTime)
                .orderByDesc(ExamRecord::getId)
                .last(currentRead ? "limit 1 for update" : "limit 1")
                .one();
    }

    /**
     * 新建一条未交卷的记录（成绩字段留到交卷时回填：还没交卷就不该有成绩）。
     */
    private ExamRecord createRecord(Long userId, ExamFormDTO form, int examType) {
        Long sectionId = form.getSectionId();
        Long courseId = resolveCourseId(form.getCourseId(), sectionId);
        String sectionName = querySectionName(sectionId);
        LocalDateTime now = LocalDateTime.now();
        return new ExamRecord()
                .setUserId(userId)
                .setCourseId(courseId)
                .setCourseName(queryCourseName(courseId))
                .setSectionId(sectionId)
                .setSectionName(sectionName)
                // schema 里没有独立的试卷表，一次练习/考试就是一个小节，所以试卷名取小节名
                .setExamName(sectionName)
                .setExamType(examType)
                .setScore(0)
                .setTotalScore(0)
                .setPassed(null)
                .setStatus(ExamConstants.RECORD_STATUS_IN_PROGRESS)
                .setDuration(0)
                .setCreateTime(now)
                .setUpdateTime(now);
    }

    /**
     * 小节下的题目id，按 question_biz 的关联顺序返回。
     */
    private List<Long> querySectionQuestionIds(Long sectionId) {
        if (sectionId == null) {
            return CollUtils.emptyList();
        }
        return bizService.lambdaQuery()
                .eq(QuestionBiz::getBizId, sectionId)
                .list()
                .stream()
                .map(QuestionBiz::getQuestionId)
                .distinct()
                .collect(Collectors.toList());
    }

    /**
     * 组装作答中的题目（不含正确答案与解析）。
     *
     * <p>题目或详情缺失的脏数据只跳过并告警，不抛异常：一道题的历史脏数据不应该让整个小节的
     * 练习打不开，学员看到「少一道题」比看到「练习页报错」要好。</p>
     */
    private List<ExamQuestionVO> buildQuestions(List<Long> questionIds) {
        if (CollUtils.isEmpty(questionIds)) {
            return CollUtils.emptyList();
        }
        Map<Long, Question> questionMap = loadQuestionMap(questionIds);
        Map<Long, QuestionDetail> detailMap = loadDetailMap(questionIds);
        List<ExamQuestionVO> list = new ArrayList<>(questionIds.size());
        for (Long questionId : questionIds) {
            Question question = questionMap.get(questionId);
            QuestionDetail detail = detailMap.get(questionId);
            if (question == null || detail == null) {
                log.warn("题目数据不完整，取题时已跳过：questionId={}", questionId);
                continue;
            }
            list.add(new ExamQuestionVO()
                    .setId(question.getId())
                    .setName(question.getName())
                    .setType(question.getType())
                    .setScore(NumberUtils.null2Zero(question.getScore()))
                    .setOptions(buildOptions(detail.getOptions()))
                    // 作答阶段绝不回传解析，理由见 ExamQuestionVO 的注释
                    .setAnalysis(null));
        }
        return list;
    }

    private Map<Long, Question> loadQuestionMap(List<Long> questionIds) {
        if (CollUtils.isEmpty(questionIds)) {
            return CollUtils.emptyMap();
        }
        return questionService.listByIds(questionIds).stream()
                .collect(Collectors.toMap(Question::getId, Function.identity()));
    }

    private Map<Long, QuestionDetail> loadDetailMap(List<Long> questionIds) {
        if (CollUtils.isEmpty(questionIds)) {
            return CollUtils.emptyMap();
        }
        return questionDetailService.listByIds(questionIds).stream()
                .collect(Collectors.toMap(QuestionDetail::getId, Function.identity()));
    }

    /**
     * 选项：DB 里是字符串数组，接口要 {@code [{key:'A', content:'...'}]}，
     * key 由下标生成（0-&gt;A、1-&gt;B…）而不是落库 —— 落库就会出现「题库改了选项顺序、
     * 历史记录里的字母跟着错位」的问题。
     */
    private static List<ExamOptionVO> buildOptions(List<String> options) {
        if (CollUtils.isEmpty(options)) {
            return CollUtils.emptyList();
        }
        List<ExamOptionVO> list = new ArrayList<>(options.size());
        for (int i = 0; i < options.size(); i++) {
            list.add(new ExamOptionVO().setKey(optionKey(i)).setContent(options.get(i)));
        }
        return list;
    }

    /**
     * 下标 -&gt; 选项字母。题库约定每题最多 10 个选项，A~J 足够；
     * 越界时兜底成 "?" 而不是抛异常，避免脏数据让整个练习打不开。
     */
    private static String optionKey(int index) {
        return index >= 0 && index < 26 ? String.valueOf((char) ('A' + index)) : "?";
    }

    /**
     * 用户答案：questionId -&gt; 答案串。
     * <p>同一题重复提交时取最后一条（正常前端不会重复传，取最后一条是为了结果可预期）。</p>
     */
    private static Map<Long, String> toAnswerMap(List<ExamDetailFormDTO> examDetails) {
        if (CollUtils.isEmpty(examDetails)) {
            return CollUtils.emptyMap();
        }
        return examDetails.stream()
                .filter(item -> item.getQuestionId() != null)
                .collect(Collectors.toMap(
                        ExamDetailFormDTO::getQuestionId,
                        item -> StringUtils.trimToEmpty(item.getAnswer()),
                        (first, last) -> last));
    }

    /**
     * 单题判分：题型以题库为准，判分规则见类注释。
     *
     * <p><b>为什么是包级（无 {@code private}）静态方法</b>：判分是纯函数（只看题型与两个答案串，
     * 不碰 DB/Redis/Spring），把它留在包级可见性上，单测就能直接调用
     * （{@code ExamRecordGradingTest}，同包）而不必起容器、也不必用反射 ——
     * 反射测私有方法会在重构时静默失效（方法名一改测试就报 {@code NoSuchMethodException}，
     * 而不是编译失败）。行为与可见性改动前完全一致，只是少了一个 {@code private}。</p>
     */
    static boolean isCorrect(QuestionType type, String userAnswer, String correctAnswer) {
        // 未作答（空串/null）永远不算对：即使题库里正确答案是空的也不能白送分
        if (StringUtils.isBlank(userAnswer) || type == null) {
            return false;
        }
        return switch (type) {
            case RADIO, MULTI, UNCERTAINTY -> normalizeChoiceAnswer(userAnswer)
                    .equals(normalizeChoiceAnswer(correctAnswer));
            case JUDGE -> isJudgeTrue(userAnswer) == isJudgeTrue(correctAnswer);
            // 主观题没有标准答案可比对，自动判分一律 0 分，等人工批阅
            case SUBJECTIVE -> false;
        };
    }

    /**
     * 选择题答案归一化：DB 与前端约定的都是「1 起始的选项序号，多选逗号分隔」。
     * <p>多选必须顺序无关（"2,1" 与 "1,2" 等价），所以拆开、去空白、排序后再比。
     * 刻意<b>不去重</b>：重复作答（"1,1"）不该和正确答案 "1" 判成一样。
     * <p>包级可见性与 {@link #isCorrect} 同因：让单测能直接锁住排序/不去重这两个边界。</p>
     */
    static String normalizeChoiceAnswer(String answer) {
        if (StringUtils.isBlank(answer)) {
            return "";
        }
        return Arrays.stream(answer.split(","))
                .map(String::trim)
                .filter(StringUtils::isNotBlank)
                .sorted()
                .collect(Collectors.joining(","));
    }

    /**
     * 判断题归一化：DB 约定 {@code 1}=正确、其它=错误（question_detail.answer 的表注释）。
     * <p>前端把判断题做成了「正确/错误」的布尔单选框，序列化到后端是 "true"/"false"
     * （老项目用 {@code answers.toString()} 也是这个格式），所以 "1" 与 "true" 都认成正确，
     * 其余（"0"/"2"/"false"/空串）一律错误。</p>
     * <p>包级可见性与 {@link #isCorrect} 同因（可直接单测的纯函数）。</p>
     */
    static boolean isJudgeTrue(String answer) {
        if (StringUtils.isBlank(answer)) {
            return false;
        }
        String value = answer.trim();
        return "1".equals(value) || "true".equalsIgnoreCase(value);
    }

    /**
     * 是否通过：得分率 &gt;= {@link ExamConstants#PASS_RATE_PERCENT}%。
     * <p>整数比较避免浮点边界误差；总分为 0（没配题、题目脏数据全被跳过）时一律不通过。</p>
     * <p>包级可见性与 {@link #isCorrect} 同因：60% 这个阈值是产品口径，必须被测试钉住。</p>
     */
    static boolean isPassed(int score, int totalScore) {
        return totalScore > 0 && (long) score * 100 >= (long) totalScore * ExamConstants.PASS_RATE_PERCENT;
    }

    /**
     * 作答时长（秒）：记录创建（首次进入练习）到交卷。
     * <p>系统时钟回拨等异常情况兜底成 0，不往库里写负数。</p>
     */
    private static int calcDuration(LocalDateTime createTime, LocalDateTime commitTime) {
        if (createTime == null || commitTime == null) {
            return 0;
        }
        long seconds = Duration.between(createTime, commitTime).getSeconds();
        return seconds <= 0 ? 0 : (int) Math.min(seconds, Integer.MAX_VALUE);
    }

    /**
     * 课程id：请求没传就按小节回查（小节本身就挂在课程下，比要求前端多传一个冗余字段可靠）。
     * <p>回查失败（课程服务不可用）时返回 null，只影响成绩单上的课程名，不影响作答与判分。</p>
     */
    private Long resolveCourseId(Long courseId, Long sectionId) {
        if (courseId != null || sectionId == null) {
            return courseId;
        }
        SectionInfoDTO sectionInfo = courseClient.sectionInfo(sectionId);
        return sectionInfo == null ? null : sectionInfo.getCourseId();
    }

    /**
     * 课程名（冗余字段）：课程服务不可用时降级为 null，列表页展示 '--'，不阻断作答。
     */
    private String queryCourseName(Long courseId) {
        if (courseId == null) {
            return null;
        }
        List<CourseSimpleInfoDTO> courses = courseClient.getSimpleInfoList(CollUtils.singletonList(courseId));
        return CollUtils.isEmpty(courses) ? null : courses.getFirst().getName();
    }

    /**
     * 小节名（冗余字段）：小节在课程服务里就是目录节点，所以走 batchQueryCatalogue。
     */
    private String querySectionName(Long sectionId) {
        if (sectionId == null) {
            return null;
        }
        List<CataSimpleInfoDTO> catalogues = courseClient.batchQueryCatalogue(CollUtils.singletonList(sectionId));
        return CollUtils.isEmpty(catalogues) ? null : catalogues.getFirst().getName();
    }
}
