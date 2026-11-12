package com.tjxt.tjaigc.Model.Vo;

/**
 * SSE 事件：正文、工具结果、错误或结束。
 */
public record ChatEventVO(String eventType, Object eventData) {}
