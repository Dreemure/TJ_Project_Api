package com.tjxt.tjlearning.Constants;

/**
 * 集中定义学习业务使用的常量。
 */
public interface LearningConstants {

    String POINTS_BOARD_TABLE_PREFIX = "points_board_";

    // ★ 点赞业务类型（QA / NOTE）的常量已下沉到 SDK 的 com.tjxt.tjmicroservice.Constants.LikeBizType。
    //   本接口里原来那份 LIKE_BIZ_TYPE_QA / LIKE_BIZ_TYPE_NOTE 已删除：
    //   它是跨服务（前端 → tj-remark → tj-learning）的契约值，而 remark 侧的
    //   LikedTimesCheckJob 也各留了一份同样的字面量，三份真相源迟早会漂移
    //   （漂移的表现是"写进去、查不到"，不报错，只是点赞图标静默不亮）。
    //   现在全项目统一引用 LikeBizType.QA / LikeBizType.NOTE。
}
