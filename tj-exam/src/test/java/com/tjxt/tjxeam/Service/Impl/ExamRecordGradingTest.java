package com.tjxt.tjxeam.Service.Impl;

import com.tjxt.tjxeam.Constats.QuestionType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 考试判分的纯逻辑单测（<b>不需要 Spring / DB / Redis，{@code mvn test} 直接可跑</b>）。
 *
 * <p>被测对象是 {@link ExamRecordServiceImpl} 里那四个包级静态方法
 * （{@code isCorrect} / {@code normalizeChoiceAnswer} / {@code isJudgeTrue} / {@code isPassed}）——
 * 它们是纯函数，不碰容器；把它们放在包级可见性上就是为了能这样直接测，不必反射
 * （反射测私有方法在重构时不会编译失败，只会静默失效）。</p>
 *
 * <p>覆盖的边界：多选顺序无关、重复答案不去重、空答案不给分、判断题的 "1"/"true" 口径、
 * 主观题永不自动给分、题型脏数据（null）不给分，以及 60% 通过阈值与「总分为 0 一律不通过」。</p>
 */
class ExamRecordGradingTest {

    // ==================== 单选 / 多选 / 不定向 ====================

    @Test
    @DisplayName("单选：用户答案与标准答案一致才得分")
    void radioCorrect() {
        assertTrue(ExamRecordServiceImpl.isCorrect(QuestionType.RADIO, "1", "1"),
                "单选答案一致应当判对");
        assertFalse(ExamRecordServiceImpl.isCorrect(QuestionType.RADIO, "2", "1"),
                "单选答案不一致不得分");
        assertFalse(ExamRecordServiceImpl.isCorrect(QuestionType.RADIO, "1", "1,2"),
                "单选只选了一个而标准答案是两个：不得分（不设部分分）");
    }

    @Test
    @DisplayName("多选：顺序无关，\"2,1\" 与 \"1,2\" 都算对")
    void multiOrderInsensitive() {
        assertTrue(ExamRecordServiceImpl.isCorrect(QuestionType.MULTI, "2,1", "1,2"),
                "多选必须顺序无关：2,1 与 1,2 应判对");
        assertTrue(ExamRecordServiceImpl.isCorrect(QuestionType.MULTI, "1,2", "1,2"),
                "多选顺序一致当然判对");
        assertTrue(ExamRecordServiceImpl.isCorrect(QuestionType.MULTI, " 2 , 1 ", "1,2"),
                "多选答案里的空格应被去掉后比较");
        assertEquals("1,2", ExamRecordServiceImpl.normalizeChoiceAnswer("2,1"),
                "归一化结果应当是升序拼接的 \"1,2\"");
    }

    @Test
    @DisplayName("多选：不去重，\"1,1\" 不等于 \"1\"")
    void multiKeepsDuplicates() {
        assertFalse(ExamRecordServiceImpl.isCorrect(QuestionType.MULTI, "1,1", "1"),
                "重复作答 1,1 不能与标准答案 1 判成一样（刻意不去重）");
        assertFalse(ExamRecordServiceImpl.isCorrect(QuestionType.MULTI, "1", "1,1"),
                "反过来同样不成立：标准答案 1,1 与作答 1 不等");
        assertEquals("1,1", ExamRecordServiceImpl.normalizeChoiceAnswer("1,1"),
                "归一化只排序、不去重");
    }

    @Test
    @DisplayName("不定向选择题：与多选同一套归一化规则")
    void uncertaintySameAsMulti() {
        assertTrue(ExamRecordServiceImpl.isCorrect(QuestionType.UNCERTAINTY, "3,1,2", "1,2,3"),
                "不定向选择题同样顺序无关");
        assertFalse(ExamRecordServiceImpl.isCorrect(QuestionType.UNCERTAINTY, "1,2", "1,2,3"),
                "少选一个不得分");
    }

    // ==================== 空答案 / 脏数据 ====================

    @Test
    @DisplayName("空答案一律不给分（不含白卷送分）")
    void blankUserAnswerNeverScores() {
        assertFalse(ExamRecordServiceImpl.isCorrect(QuestionType.RADIO, "", "1"), "空串不得分");
        assertFalse(ExamRecordServiceImpl.isCorrect(QuestionType.RADIO, null, "1"), "null 不得分");
        assertFalse(ExamRecordServiceImpl.isCorrect(QuestionType.MULTI, "   ", "1"), "纯空白不得分");
        assertFalse(ExamRecordServiceImpl.isCorrect(QuestionType.JUDGE, "", "1"), "判断题空作答不得分");
    }

    @Test
    @DisplayName("标准答案为空时也不给分：题库脏数据不能白送分")
    void blankCorrectAnswerNeverScores() {
        assertFalse(ExamRecordServiceImpl.isCorrect(QuestionType.RADIO, "1", null),
                "标准答案为 null 时不得分");
        assertFalse(ExamRecordServiceImpl.isCorrect(QuestionType.RADIO, "1", ""),
                "标准答案为空串时不得分");
        assertEquals("", ExamRecordServiceImpl.normalizeChoiceAnswer(null),
                "null 归一化成空串");
        assertEquals("", ExamRecordServiceImpl.normalizeChoiceAnswer(" "),
                "空白归一化成空串");
    }

    @Test
    @DisplayName("题型为 null（题库脏数据）时不判对")
    void nullTypeNeverScores() {
        assertFalse(ExamRecordServiceImpl.isCorrect(null, "1", "1"),
                "题型缺失时不许判对，否则脏数据等于送分");
    }

    // ==================== 判断题 ====================

    @Test
    @DisplayName("判断题：\"1\" / \"true\" 视为正确")
    void judgeTrueValues() {
        assertTrue(ExamRecordServiceImpl.isJudgeTrue("1"));
        assertTrue(ExamRecordServiceImpl.isJudgeTrue("true"));
        assertTrue(ExamRecordServiceImpl.isJudgeTrue("TRUE"), "大小写不敏感");
        assertTrue(ExamRecordServiceImpl.isJudgeTrue(" true "), "前后空格应被 trim");
        assertTrue(ExamRecordServiceImpl.isCorrect(QuestionType.JUDGE, "true", "1"),
                "前端传 true、题库存 1：判对");
        assertTrue(ExamRecordServiceImpl.isCorrect(QuestionType.JUDGE, "1", "true"),
                "反向同样判对");
    }

    @Test
    @DisplayName("判断题：其余取值（含 \"false\" / \"0\"）一律视为错误")
    void judgeFalseValues() {
        assertFalse(ExamRecordServiceImpl.isJudgeTrue("false"));
        assertFalse(ExamRecordServiceImpl.isJudgeTrue("0"));
        assertFalse(ExamRecordServiceImpl.isJudgeTrue("2"));
        assertFalse(ExamRecordServiceImpl.isJudgeTrue(""));
        assertFalse(ExamRecordServiceImpl.isJudgeTrue(null));
        assertFalse(ExamRecordServiceImpl.isCorrect(QuestionType.JUDGE, "false", "1"),
                "作答 false（错误）对标准答案 1（正确）：不得分");
        assertFalse(ExamRecordServiceImpl.isCorrect(QuestionType.JUDGE, "0", "1"),
                "作答 0（错误）对标准答案 1（正确）：不得分");
    }

    @Test
    @DisplayName("判断题：\"false\" 与 \"0\" 都归为「错误」，所以二者互判为对")
    void judgeFalseAgainstFalseIsCorrect() {
        // 这里锁定的是「DB 只有 1=正确、其它=错误」这一口径的推论：
        // 标准答案 0（错误）时，作答 false 也被归为错误，两者相等 → 判对。
        // 不是漏洞，而是"判断题只有两种取值"的必然结果；写出来是为了让它被看见而不是被猜。
        assertTrue(ExamRecordServiceImpl.isCorrect(QuestionType.JUDGE, "false", "0"),
                "作答 false 与标准答案 0 都表示「错误」，应判对");
    }

    // ==================== 主观题 ====================

    @Test
    @DisplayName("主观题：自动判分一律 0 分（isCorrect=false），等人工批阅")
    void subjectiveNeverAutoScores() {
        assertFalse(ExamRecordServiceImpl.isCorrect(QuestionType.SUBJECTIVE, "我的作答", "标准答案"),
                "主观题不做自动比对，一律判错（0 分）");
        assertFalse(ExamRecordServiceImpl.isCorrect(QuestionType.SUBJECTIVE, "标准答案", "标准答案"),
                "即使作答与标准答案一模一样也不自动给分（没有标准答案语义）");
        assertFalse(ExamRecordServiceImpl.isCorrect(QuestionType.SUBJECTIVE, "", ""),
                "主观题空作答同样 0 分");
    }

    // ==================== passed 阈值 ====================

    @Test
    @DisplayName("通过阈值：score*100 >= totalScore*60 才算通过")
    void passRateBoundary() {
        assertTrue(ExamRecordServiceImpl.isPassed(60, 100), "正好 60% 应通过（含等号）");
        assertTrue(ExamRecordServiceImpl.isPassed(61, 100), "61% 通过");
        assertFalse(ExamRecordServiceImpl.isPassed(59, 100), "59% 不通过");
        assertTrue(ExamRecordServiceImpl.isPassed(3, 5), "3/5 正好 60% 应通过");
        assertFalse(ExamRecordServiceImpl.isPassed(2, 5), "2/5 = 40% 不通过");
        assertTrue(ExamRecordServiceImpl.isPassed(6, 10), "6/10 正好 60% 应通过");
        assertFalse(ExamRecordServiceImpl.isPassed(0, 100), "0 分不通过");
    }

    @Test
    @DisplayName("总分为 0 时一律不通过（0/0 不能算全对）")
    void zeroTotalNeverPasses() {
        assertFalse(ExamRecordServiceImpl.isPassed(0, 0),
                "总分为 0（没配题）时不能把 0/0 算成全对");
        assertFalse(ExamRecordServiceImpl.isPassed(100, 0),
                "总分口径异常（小于得分）时同样不通过，不能凭空判通过");
    }

    @Test
    @DisplayName("阈值用 long 比较：大分值不会因 int 乘法溢出误判")
    void passRateDoesNotOverflow() {
        // (long)1e9*100 = 1e11 < (long)2e9*60 = 1.2e11 → 不通过。
        // 若用 int 相乘，1e9*100 会溢出成负数从而误判为通过。
        assertFalse(ExamRecordServiceImpl.isPassed(1_000_000_000, 2_000_000_000),
                "大分值边界必须按 long 计算，不能溢出误判通过");
        assertTrue(ExamRecordServiceImpl.isPassed(Integer.MAX_VALUE, Integer.MAX_VALUE),
                "满分自身当然通过（同时验证不会溢出成负数）");
    }
}
