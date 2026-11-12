package com.tjxt.tjaigc.Entity;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 学习助手会话与最近的消息。
 */
@Data
public class ChatSession {
    private String id;
    private String title = "新会话";
    private long updatedAt;
    private List<Map<String, Object>> messages = new ArrayList<>();
}
