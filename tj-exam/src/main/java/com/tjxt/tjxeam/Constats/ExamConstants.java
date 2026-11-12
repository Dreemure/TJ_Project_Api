package com.tjxt.tjxeam.Constats;

/**
 * 练习/考试的业务常量。
 *
 * <p>这些是「判定标准」而不是实现细节：通过阈值、记录类型都会体现在学员看到的成绩单上，
 * 集中放在这里是为了让前后端和产品对同一个数字，改的时候只有一处。</p>
 */
public interface ExamConstants {

    /**
     * 通过阈值：得分率 >= 60% 判定通过（即 score * 100 >= totalScore * 60）。
     * <p>用整数比较而不是浮点：避免 59.99999% 这类边界因精度被判成通过。</p>
     */
    int PASS_RATE_PERCENT = 60;

    /**
     * 记录类型：1 练习（取题接口不传 type 时的默认值）
     */
    int EXAM_TYPE_PRACTICE = 1;

    /**
     * 记录类型：2 考试
     */
    int EXAM_TYPE_EXAM = 2;
}
