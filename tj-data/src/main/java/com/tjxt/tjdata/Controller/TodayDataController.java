package com.tjxt.tjdata.Controller;

import com.tjxt.tjdata.Model.Dto.TodayDataDTO;
import com.tjxt.tjdata.Model.Vo.TodayDataVO;
import com.tjxt.tjdata.Service.ITodayDataService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * 提供今日经营指标相关的 HTTP 接口。
 */
@RestController
@RequestMapping("/v2/data/today")
@Tag(name = "今日数据相关接口")
public class TodayDataController {

    @Autowired
    private ITodayDataService todayDataService;

    /**
     * 获取今日数据。
     *
     * @return 今日数据
     */
    @GetMapping
    @Operation(summary = "获取今日数据")
    public TodayDataVO get(){
        return todayDataService.get();
    }

    /**
     * 设置线上数据。
     *
     * @param todayDataDTO 调用方传入的今日数据数据
     */
    @PreAuthorize("hasAuthority('data:manage')") // 原：@PreAuthorize("hasRole('STAFF')")
    @PutMapping("set")
    @Operation(summary = "设置线上数据")
    public void set(@RequestBody TodayDataDTO todayDataDTO){
        todayDataService.set(todayDataDTO);
    }

}
