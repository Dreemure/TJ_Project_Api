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

    @Operation(summary = "查询知识库条目")
    @GetMapping
    public List<Map<String, String>> list() {
        CurrentUser.requireEmployee();
        return knowledgeService.list();
    }

    @Operation(summary = "批量添加知识库条目")
    @PostMapping
    public void add(@RequestBody List<String> messages) throws Exception {
        CurrentUser.requireEmployee();
        knowledgeService.add(messages);
    }

    @Operation(summary = "删除知识库条目")
    @DeleteMapping("/{id}")
    public void delete(@PathVariable String id) {
        CurrentUser.requireEmployee();
        knowledgeService.delete(id);
    }

    @Operation(summary = "分页查询知识库文档")
    @GetMapping("/documents")
    public List<IKnowledgeService.Document> documents(@RequestParam(defaultValue = "0") int offset) {
        CurrentUser.requireEmployee();
        return knowledgeService.documents(Math.max(0, offset), 20);
    }

    @Operation(summary = "新建知识库文档草稿")
    @PostMapping("/documents")
    public void create(@RequestBody IKnowledgeService.Draft draft) {
        CurrentUser.requireEmployee();
        knowledgeService.save(null, draft);
    }

    @Operation(summary = "更新知识库文档草稿")
    @PutMapping("/documents/{id}")
    public void update(@PathVariable String id, @RequestBody IKnowledgeService.Draft draft) {
        CurrentUser.requireEmployee();
        knowledgeService.save(id, draft);
    }

    @Operation(summary = "发布知识库文档版本")
    @PostMapping("/documents/{id}/publish")
    public void publish(@PathVariable String id, @RequestParam int version) throws Exception {
        CurrentUser.requireEmployee();
        knowledgeService.publish(id, version);
    }
}
