package com.tjxt.tjaigc.Support;

import com.tjxt.tjaigc.Entity.ChatSession;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;

import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 一次生成任务持有的状态。
 */
public record ChatGenerationTask(
        LoginUserDTO user,
        ChatSession session,
        String key,
        String runId,
        SseEmitter emitter,
        AtomicBoolean cancelled,
        AtomicBoolean timedOut,
        AtomicBoolean finishing,
        StringBuilder output) {}
