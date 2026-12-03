package com.tjxt.tjaigc.Controller;

import com.tjxt.tjaigc.Config.AiProperties;
import com.tjxt.tjaigc.Model.Vo.AiCapabilitiesVO;
import com.tjxt.tjaigc.Support.CurrentUser;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.*;

/**
 * 向前端提供对话、语音功能的启用状态。
 */
@RestController
@Tag(name = "助手功能状态")
@RequiredArgsConstructor
public class CapabilityController {
    private final AiProperties properties;

    /**
     * 查询助手功能启用状态。
     *
     * @return 当前环境支持的学习助手功能及其启用状态
     */
    @Operation(summary = "查询助手功能启用状态")
    @GetMapping("/capabilities")
    public AiCapabilitiesVO capabilities() {
        CurrentUser.requireLogin();
        boolean chatEnabled = !properties.getApiKey().isBlank();
        boolean audioEnabled =
                !properties.getAudioApiKey().isBlank() && !properties.getAudioBaseUrl().isBlank();
        return new AiCapabilitiesVO(chatEnabled, audioEnabled);
    }
}
