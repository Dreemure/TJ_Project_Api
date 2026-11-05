package com.tjxt.tjaigc.Service.Impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.tjxt.tjaigc.Client.ModelClient;
import com.tjxt.tjaigc.Service.IKnowledgeService;
import com.tjxt.tjaigc.Support.VectorSimilarity;
import com.tjxt.tjcommon.Exceptions.BadRequestException;

import lombok.RequiredArgsConstructor;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 保存资料及其向量，检索相关内容供模型回答时参考。
 */
@Service
@RequiredArgsConstructor
public class KnowledgeServiceImpl implements IKnowledgeService {
    private static final String KNOWLEDGE_KEY = "aigc:knowledge";
    private static final int MAX_DOCUMENTS = 500;
    private static final double MIN_SIMILARITY = 0.6;
    private final StringRedisTemplate redis;
    private final ModelClient model;

    @Override
    public List<Map<String, String>> list() {
        List<Map<String, String>> documents = new ArrayList<>();
        for (var entry : redis.opsForHash().entries(KNOWLEDGE_KEY).entrySet()) {
            JSONObject document = JSON.parseObject(entry.getValue().toString());
            documents.add(
                    Map.of("id", entry.getKey().toString(), "text", document.getString("text")));
        }
        return documents;
    }

    @Override
    public void add(List<String> texts) throws Exception {
        validateDocuments(texts);
        if (redis.opsForHash().size(KNOWLEDGE_KEY) + texts.size() > MAX_DOCUMENTS) {
            throw new BadRequestException("学习版知识库最多保存 500 条资料");
        }
        // 整批向量化成功后再写入，避免中途失败时只保存部分资料。
        Map<String, String> documents = new LinkedHashMap<>();
        for (String text : texts) {
            List<Double> vector = model.embed(text);
            String document = JSON.toJSONString(Map.of("text", text, "vector", vector));
            documents.put(UUID.randomUUID().toString(), document);
        }
        redis.opsForHash().putAll(KNOWLEDGE_KEY, documents);
    }

    @Override
    public void delete(String id) {
        redis.opsForHash().delete(KNOWLEDGE_KEY, id);
    }

    @Override
    public String context(String question) throws Exception {
        if (redis.opsForHash().size(KNOWLEDGE_KEY) == 0) {
            return "";
        }
        List<Double> questionVector = model.embed(question);
        List<Map.Entry<Double, String>> matches = new ArrayList<>();
        for (Object value : redis.opsForHash().values(KNOWLEDGE_KEY)) {
            JSONObject document = JSON.parseObject(value.toString());
            List<Double> documentVector = document.getJSONArray("vector").toJavaList(Double.class);
            double score = VectorSimilarity.cosine(questionVector, documentVector);
            if (score >= MIN_SIMILARITY) {
                matches.add(Map.entry(score, document.getString("text")));
            }
        }
        // 按相似度取前六条资料，减少无关内容进入模型上下文。
        return matches.stream()
                .sorted(Map.Entry.<Double, String>comparingByKey().reversed())
                .limit(6)
                .map(Map.Entry::getValue)
                .collect(Collectors.joining("\n\n"));
    }

    private void validateDocuments(List<String> texts) {
        if (texts == null || texts.isEmpty() || texts.size() > 20) {
            throw new BadRequestException("每次提交 1 至 20 条资料");
        }
        for (String text : texts) {
            if (text == null || text.isBlank() || text.length() > 4000) {
                throw new BadRequestException("每条资料须为 1 至 4000 字");
            }
        }
    }
}
