package com.tjxt.tjaigc.Service;

import java.util.List;
import java.util.Map;

/**
 * 知识资料管理与相关内容检索。
 */
public interface IKnowledgeService {
    /**
     * 读取知识库检索条目。
     *
     * @return 可维护的知识库条目列表
     */
    List<Map<String, String>> list();

    /**
     * 批量添加知识库条目。
     *
     * @param texts 待加入知识库的文本列表
     * @throws Exception 依赖服务调用或本次业务处理失败时
     */
    void add(List<String> texts) throws Exception;

    /**
     * 删除指定知识库条目。
     *
     * @param id 要删除的知识库条目 ID
     */
    void delete(String id);

    /**
     * 查询知识库文档管理列表。
     *
     * @param offset 从零开始的查询偏移量
     * @param size 本页请求的文档数量
     * @return 文档列表
     */
    List<Document> documents(int offset, int size);

    /**
     * 保存知识库文档草稿。
     *
     * @param id 要修改的文档 ID，创建草稿时可传 {@code null}
     * @param draft 待提交的草稿数据
     */
    void save(String id, Draft draft);

    /**
     * 发布指定版本的知识库文档。
     *
     * @param id 要发布的文档 ID
     * @param version 本次发布的文档版本号
     * @throws Exception 依赖服务调用或本次业务处理失败时
     */
    void publish(String id, int version) throws Exception;

    /**
     * 按输入查找相关知识段落。
     *
     * @param question 用户输入的问题
     * @return 与输入相关的知识片段及引用信息
     * @throws Exception 依赖服务调用或本次业务处理失败时
     */
    List<Reference> search(String question) throws Exception;

    /**
     * 承载知识库文档的草稿内容。
     */
    record Draft(String title, String source, String text, int version) {}

    /**
     * 承载知识库文档管理页所需的文档信息。
     */
    record Document(String id, String title, String source, String text, int version, String status,
                    Integer publishedVersion) {}

    /**
     * 承载问答结果中的知识库引用。
     */
    record Reference(String id, String title, String source, int version, int chunk, String text) {}
}
