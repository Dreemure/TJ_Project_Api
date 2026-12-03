package com.tjxt.tjlearning.Controller;

import com.tjxt.tjlearning.Model.Vo.SignResultVO;
import com.tjxt.tjlearning.Service.ISignRecordService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 提供签到记录相关的 HTTP 接口。
 */
@Tag(name = "签到相关接口")
@RestController
@RequestMapping("/v2/sign-records")
@RequiredArgsConstructor
public class SignRecordController {

    private final ISignRecordService recordService;

    /**
     * 新增签到记录。
     *
     * @return 签到结果
     */
    @PostMapping
    @Operation(description = "签到功能接口")
    public SignResultVO addSignRecords(){
        return recordService.addSignRecords();
    }

    /**
     * 查询签到记录。
     *
     * @return byte
     */
    @GetMapping
    @Operation(description = "查询签到记录")
    public Byte[] querySignRecords(){
        return recordService.querySignRecords();
    }
}

