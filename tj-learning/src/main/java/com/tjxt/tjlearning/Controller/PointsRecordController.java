package com.tjxt.tjlearning.Controller;

import com.tjxt.tjlearning.Model.Vo.PointsStatisticsVO;
import com.tjxt.tjlearning.Service.IPointsRecordService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * <p>
 * 学习积分记录，每个月底清零 控制器
 * </p>
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/v2/points")
@Tag(name = "积分相关接口")
public class PointsRecordController {

    private final IPointsRecordService pointsRecordService;

    /**
     * 查询当前用户积分今日。
     *
     * @return 积分statistics列表
     */
    @Operation(description = "查询我的今日积分")
    @GetMapping("today")
    public List<PointsStatisticsVO> queryMyPointsToday(){
        return pointsRecordService.queryMyPointsToday();
    }
}

