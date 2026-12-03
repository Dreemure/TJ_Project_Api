package com.tjxt.tjaigc.Service.Impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.tjxt.tjaigc.Client.ModelClient;
import com.tjxt.tjaigc.Config.AiProperties;
import com.tjxt.tjaigc.Service.IKnowledgeService;
import com.tjxt.tjaigc.Support.AiContentGuard;
import com.tjxt.tjaigc.Support.VectorSimilarity;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.UUID;

/** 保存知识库资料，发布时生成向量，检索时提供来源。 */
@Service
@Slf4j
@RequiredArgsConstructor
public class KnowledgeServiceImpl implements IKnowledgeService {
    private static final String LEGACY_KEY = "aigc:knowledge";
    private static final String FIELDS = "id, title, source, text, version, status, published_version";
    private static final double MIN_SIMILARITY = 0.6;

    private final StringRedisTemplate redis;
    private final JdbcTemplate jdbc;
    private final ModelClient model;
    private final AiProperties properties;
    private final AiContentGuard guard;

    @Override
    public List<Map<String, String>> list() {
        return documents(0, 500).stream().map(doc -> Map.of("id", doc.id(), "text", doc.text())).toList();
    }

    @Override
    public List<Document> documents(int offset, int size) {
        importLegacy();
        return jdbc.query("SELECT " + FIELDS + " FROM knowledge_document WHERE status <> 'deleted'"
                + " ORDER BY updated_at DESC, id LIMIT ? OFFSET ?", (row, n) ->
                new Document(row.getString("id"), row.getString("title"), row.getString("source"),
                        row.getString("text"), row.getInt("version"), row.getString("status"),
                        row.getObject("published_version", Integer.class)), size, offset);
    }

    @Override
    public void add(List<String> texts) throws Exception {
        if (texts == null || texts.isEmpty() || texts.size() > 20) {
            throw new BadRequestException("每次提交 1 至 20 条资料");
        }
        // 旧接口保留直接发布的行为。整个批次向量化成功后才写入。
        List<Object[]> rows = new ArrayList<>();
        for (String text : texts) {
            String value = cleanText(text, 4000);
            rows.add(new Object[] {UUID.randomUUID().toString(), value,
                    embeddingFingerprint(), vectors(value)});
        }
        saveLegacyBatch(rows);
    }

    private void saveLegacyBatch(List<Object[]> rows) {
        // 一条 INSERT 写完整批次，数据库拒绝时不会只写入部分资料。
        String values = String.join(",", java.util.Collections.nCopies(rows.size(),
                "(?,'学习资料','',?,'published',1,'学习资料','',?,?)"));
        jdbc.update("INSERT INTO knowledge_document (id,title,source,text,status,published_version,published_title,"
                + "published_source,embedding_model,chunks) VALUES " + values,
                rows.stream().flatMap(java.util.Arrays::stream).toArray());
    }

    @Override
    public void save(String id, Draft draft) {
        String title = cleanText(draft.title(), 120);
        String source = draft.source() == null || draft.source().isBlank() ? "" : cleanText(draft.source(), 300);
        String text = cleanText(draft.text(), 4000);
        if (id == null) {
            jdbc.update("INSERT INTO knowledge_document (id,title,source,text) VALUES (?,?,?,?)",
                    UUID.randomUUID().toString(), title, source, text);
            return;
        }
        validateId(id);
        requireUpdated(jdbc.update("""
                UPDATE knowledge_document SET title=?, source=?, text=?, status='draft', version=version+1
                WHERE id=? AND version=? AND status <> 'deleted'
                """, title, source, text, id, draft.version()));
    }

    @Override
    public void publish(String id, int version) throws Exception {
        validateId(id);
        String text = jdbc.query("SELECT text FROM knowledge_document WHERE id=? AND version=? AND status <> 'deleted'",
                (row, index) -> row.getString(1), id, version).stream().findFirst().orElse(null);
        if (text == null) throw conflict();
        String chunks = vectors(guard.input(text));
        requireUpdated(jdbc.update("""
                UPDATE knowledge_document SET status='published', embedding_model=?, chunks=?,
                    published_title=title, published_source=source, published_version=? + 1, version=version+1
                WHERE id=? AND version=? AND status <> 'deleted'
                """, embeddingFingerprint(), chunks, version, id, version));
    }

    @Override
    public void delete(String id) {
        validateId(id);
        importLegacy();
        jdbc.update("""
                UPDATE knowledge_document SET title='', source='', text='', status='deleted',
                    chunks=NULL, embedding_model=NULL, published_version=NULL, published_title=NULL,
                    published_source=NULL, version=version+1 WHERE id=? AND status <> 'deleted'
                """, id);
    }

    @Override
    public List<Reference> search(String question) throws Exception {
        String fingerprint = embeddingFingerprint();
        if (jdbc.queryForList("""
                SELECT id FROM knowledge_document WHERE embedding_model=? AND published_version IS NOT NULL LIMIT 1
                """, String.class, fingerprint).isEmpty()) return List.of();
        List<Double> query = model.embed(question);
        var matches = new PriorityQueue<>(Comparator.comparingDouble(Match::score));
        try (var docs = jdbc.queryForStream("""
                SELECT id,published_title,published_source,published_version,chunks FROM knowledge_document
                WHERE embedding_model=? AND published_version IS NOT NULL
                """, (row, index) -> new Indexed(row.getString("id"), row.getString("published_title"),
                row.getString("published_source"), row.getInt("published_version"),
                JSON.parseArray(row.getString("chunks"), Chunk.class)), fingerprint)) {
            docs.forEach(doc -> {
                int number = 0;
                for (Chunk chunk : doc.chunks()) {
                    double score = VectorSimilarity.cosine(query, chunk.vector());
                    number++;
                    if (score >= MIN_SIMILARITY) {
                        matches.add(new Match(score, new Reference(doc.id(), doc.title(), doc.source(),
                                doc.version(), number, chunk.text())));
                        if (matches.size() > 6) matches.poll();
                    }
                }
            });
        }
        return matches.stream().sorted(Comparator.comparingDouble(Match::score).reversed())
                .limit(6).map(Match::reference).toList();
    }

    private void importLegacy() {
        Map<Object, Object> documents;
        try {
            documents = redis.opsForHash().entries(LEGACY_KEY);
        } catch (RuntimeException e) {
            log.debug("旧知识库暂不可读取", e);
            return;
        }
        for (var entry : documents.entrySet()) {
            String id = entry.getKey().toString();
            if (!id.matches("[a-f0-9-]{36}")) continue;
            String text = JSONObject.parseObject(entry.getValue().toString()).getString("text");
            if (text == null || text.isBlank() || text.length() > 4000) continue;
            jdbc.update("""
                    INSERT INTO knowledge_document (id,title,source,text) VALUES (?,'旧版资料','',?)
                    ON DUPLICATE KEY UPDATE id=knowledge_document.id
                    """, id, guard.clean(text));
            // 成功写入后才移除旧副本，重复执行不会覆盖新版本或恢复已删资料。
            try {
                redis.opsForHash().delete(LEGACY_KEY, id);
            } catch (RuntimeException e) {
                log.debug("旧知识库副本暂未清理", e);
            }
        }
    }

    private String vectors(String text) throws Exception {
        List<Chunk> chunks = new ArrayList<>();
        int[] points = text.codePoints().toArray();
        for (int start = 0; start < points.length; start += 600) {
            int end = Math.min(start + 700, points.length);
            String part = new String(points, start, end - start);
            chunks.add(new Chunk(part, model.embed(part)));
            if (end == points.length) break;
        }
        return JSON.toJSONString(chunks);
    }

    private String embeddingFingerprint() {
        String identity = properties.getBaseUrl().replaceAll("/+$", "") + "\n" + properties.getEmbeddingModel();
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(identity.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private String cleanText(String text, int limit) {
        if (text == null || text.isBlank() || text.length() > limit) {
            throw new BadRequestException("请填写有效资料，长度不能超过 " + limit + " 字");
        }
        String safe = guard.input(text.strip());
        if (safe.length() > limit) throw new BadRequestException("脱敏后的资料超出长度限制");
        return safe;
    }

    private void validateId(String id) {
        if (id == null || !id.matches("[a-f0-9-]{36}")) throw new BadRequestException("资料编号无效");
    }

    private void requireUpdated(int rows) {
        if (rows != 1) throw conflict();
    }

    private BadRequestException conflict() {
        return new BadRequestException(409, "资料已有更新，请刷新后再操作");
    }

    /**
     * 承载切分后的知识段落及其关联信息。
     */
    public record Chunk(String text, List<Double> vector) {}
    private record Indexed(String id, String title, String source, int version, List<Chunk> chunks) {}
    private record Match(double score, Reference reference) {}
}
