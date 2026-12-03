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

    /**
     * 将一条结构化事件发送给 SSE 客户端。
     *
     * @param emitter 发送事件所用的 SSE 连接
     * @param type 传入的类型
     * @param data 要封装的业务数据
     */
    public static void send(SseEmitter emitter, String type, Object data) {
        try {
            String json = JSON.toJSONString(new ChatEventVO(type, data));
            emitter.send(SseEmitter.event().data(json));
        } catch (Exception e) {
            throw new CancellationException();
        }
    }

    /**
     * 尝试发送 SSE 事件并由本方法处理发送异常。
     *
     * @param emitter 发送事件所用的 SSE 连接
     * @param type 传入的类型
     * @param data 要封装的业务数据
     */
    public static void sendQuietly(SseEmitter emitter, String type, Object data) {
        try {
            send(emitter, type, data);
        } catch (CancellationException ignored) {
            // 连接已关闭，无需再发送结束通知。
        }
    }

    /**
     * 向 SSE 客户端发送心跳以维持流式连接。
     *
     * @param emitter 发送事件所用的 SSE 连接
     */
    public static void heartbeat(SseEmitter emitter) {
        try {
            emitter.send(SseEmitter.event().comment("ping"));
        } catch (Exception e) {
            throw new CancellationException();
        }
    }
}
