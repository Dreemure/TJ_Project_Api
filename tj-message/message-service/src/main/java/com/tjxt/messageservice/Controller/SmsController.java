package com.tjxt.messageservice.Controller;

import com.tjxt.messagedomain.Model.Dto.SmsInfoDTO;
import com.tjxt.messageservice.Service.ISmsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 提供短信相关的 HTTP 接口。
 */
@Tag(name = "短信发送控制器")
@RestController
@RequestMapping("/v2/sms")
@RequiredArgsConstructor
public class SmsController {

    private final ISmsService smsService;

    /**
     * 提交短信发送请求。
     *
     * @param smsInfoDTO 调用方传入的短信信息数据
     */
    @Operation(summary = "同步发送短信")
    @PostMapping("message")
    public void sendMessage(@RequestBody SmsInfoDTO smsInfoDTO){
        smsService.sendMessageAsync(smsInfoDTO);
    }
}
