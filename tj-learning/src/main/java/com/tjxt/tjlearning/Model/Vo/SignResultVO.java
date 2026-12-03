package com.tjxt.tjlearning.Model.Vo;

import com.alibaba.fastjson2.annotation.JSONField;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 签到结果。
 */
@Data
@Schema(description = "签到结果")
public class SignResultVO {

    @Schema(description = "连续签到天数")
    private Integer signDays;

    @Schema(description = "签到得分")
    private Integer signPoints = 1;

    @Schema(description = "连续签到奖励积分，连续签到超过7天以上才有奖励")
    private Integer rewardPoints;

    /**
     * 处理总量积分。
     *
     * @return 该计算或查询得到的数值
     */
    @JSONField(serialize = false, deserialize = false)
    public int totalPoints(){
        return signPoints + rewardPoints;
    }
}

