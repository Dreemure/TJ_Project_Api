package com.tjxt.tjdata.Controller;

import com.tjxt.tjdata.Model.Dto.TodayDataDTO;
import com.tjxt.tjdata.Model.Vo.TodayDataVO;
import com.tjxt.tjdata.Service.ITodayDataService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/data/today")
@Tag(name = "今日数据相关接口")
public class TodayDataController {

    @Autowired
    private ITodayDataService todayDataService;

    @GetMapping
    @Operation(description = "获取今日数据")
    public TodayDataVO get(){
        return todayDataService.get();
    }

    @PutMapping("set")
    @Operation(description = "设置线上数据")
    public void set(@RequestBody TodayDataDTO todayDataDTO){
        todayDataService.set(todayDataDTO);
    }

}
