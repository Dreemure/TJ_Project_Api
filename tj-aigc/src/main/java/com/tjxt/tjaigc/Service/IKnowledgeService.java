package com.tjxt.tjaigc.Service;

import java.util.List;
import java.util.Map;

/**
 * 知识资料管理与相关内容检索。
 */
public interface IKnowledgeService {
    List<Map<String, String>> list();

    void add(List<String> texts) throws Exception;

    void delete(String id);

    String context(String question) throws Exception;
}
