package com.tjxt.tjaigc.Controller;

import com.tjxt.tjaigc.Service.IKnowledgeService;
import com.tjxt.tjaigc.Support.CurrentUser;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 知识库维护接口，仅管理端员工可操作。
 */
@RestController
@RequestMapping("/embedding")
@Tag(name = "助手知识库")
@RequiredArgsConstructor
public class KnowledgeController {
    private final IKnowledgeService knowledgeService;

    /**
     * 查询知识库条目。
     *
     * @return 已有知识条目的 ID 和文本
     */
    @Operation(summary = "查询知识库条目")
    @GetMapping
    public List<Map<String, String>> list() {
        CurrentUser.requireEmployee();
        return knowledgeService.list();
    }

    /**
     * 批量添加知识库条目。
     *
     * @param messages 需要加入知识库的文本列表
     * @throws Exception 依赖服务调用或本次业务处理失败时
     */
    @Operation(summary = "批量添加知识库条目")
    @PostMapping
    public void add(@RequestBody List<String> messages) throws Exception {
        CurrentUser.requireEmployee();
        knowledgeService.add(messages);
    }

    /**
     * 删除知识库条目。
     *
     * @param id 待删除知识库条目的 ID
     */
    @Operation(summary = "删除知识库条目")
    @DeleteMapping("/{id}")
    public void delete(@PathVariable String id) {
        CurrentUser.requireEmployee();
        knowledgeService.delete(id);
    }

    /**
     * 分页查询知识库文档。
     *
     * @param offset 从文档列表跳过的记录数，负值按零处理
     * @return 从指定偏移量开始返回的文档列表，每次最多 20 条
     */
    @Operation(summary = "分页查询知识库文档")
    @GetMapping("/documents")
    public List<IKnowledgeService.Document> documents(@RequestParam(defaultValue = "0") int offset) {
        CurrentUser.requireEmployee();
        return knowledgeService.documents(Math.max(0, offset), 20);
    }

    /**
     * 新建知识库文档草稿。
     *
     * @param draft 待提交的草稿数据
     */
    @Operation(summary = "新建知识库文档草稿")
    @PostMapping("/documents")
    public void create(@RequestBody IKnowledgeService.Draft draft) {
        CurrentUser.requireEmployee();
        knowledgeService.save(null, draft);
    }

    /**
     * 更新知识库文档草稿。
     *
     * @param id 要修改的知识库文档 ID
     * @param draft 待提交的草稿数据
     */
    @Operation(summary = "更新知识库文档草稿")
    @PutMapping("/documents/{id}")
    public void update(@PathVariable String id, @RequestBody IKnowledgeService.Draft draft) {
        CurrentUser.requireEmployee();
        knowledgeService.save(id, draft);
    }

    /**
     * 发布知识库文档版本。
     *
     * @param id 要发布的知识库文档 ID
     * @param version 本次发布的文档版本号
     * @throws Exception 依赖服务调用或本次业务处理失败时
     */
    @Operation(summary = "发布知识库文档版本")
    @PostMapping("/documents/{id}/publish")
    public void publish(@PathVariable String id, @RequestParam int version) throws Exception {
        CurrentUser.requireEmployee();
        knowledgeService.publish(id, version);
    }
}
