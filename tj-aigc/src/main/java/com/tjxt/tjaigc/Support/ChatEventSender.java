package com.tjxt.tjaigc.Support;

import com.alibaba.fastjson2.JSON;
import com.tjxt.tjaigc.Model.Vo.ChatEventVO;

import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.concurrent.CancellationException;

/**
 * 统一发送 SSE 事件，将连接关闭转换为生成取消信号。
 */
public final class ChatEventSender {
    private ChatEventSender() {}

    public static void send(SseEmitter emitter, String type, Object data) {
        try {
            String json = JSON.toJSONString(new ChatEventVO(type, data));
            emitter.send(SseEmitter.event().data(json));
        } catch (Exception e) {
            throw new CancellationException();
        }
    }

    public static void sendQuietly(SseEmitter emitter, String type, Object data) {
        try {
            send(emitter, type, data);
        } catch (CancellationException ignored) {
            // 连接已关闭，无需再发送结束通知。
        }
    }

    public static void heartbeat(SseEmitter emitter) {
        try {
            emitter.send(SseEmitter.event().comment("ping"));
        } catch (Exception e) {
            throw new CancellationException();
        }
    }
}
