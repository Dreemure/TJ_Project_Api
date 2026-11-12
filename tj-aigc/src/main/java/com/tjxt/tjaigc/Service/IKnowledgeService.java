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

    List<Document> documents(int offset, int size);

    void save(String id, Draft draft);

    void publish(String id, int version) throws Exception;

    List<Reference> search(String question) throws Exception;

    record Draft(String title, String source, String text, int version) {}

    record Document(String id, String title, String source, String text, int version, String status,
                    Integer publishedVersion) {}

    record Reference(String id, String title, String source, int version, int chunk, String text) {}
}
