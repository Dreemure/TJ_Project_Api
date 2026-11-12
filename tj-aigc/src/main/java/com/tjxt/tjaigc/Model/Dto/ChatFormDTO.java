package com.tjxt.tjaigc.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 对话请求，包含会话标识和本次问题。
 */
@Schema(description = "对话请求")
public record ChatFormDTO(String sessionId, String question, String regenerateMessageId) {}
