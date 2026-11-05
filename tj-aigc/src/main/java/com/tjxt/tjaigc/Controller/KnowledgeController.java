package com.tjxt.tjaigc.Controller;

import com.tjxt.tjaigc.Service.IKnowledgeService;
import com.tjxt.tjaigc.Support.CurrentUser;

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

    @GetMapping
    public List<Map<String, String>> list() {
        CurrentUser.requireEmployee();
        return knowledgeService.list();
    }

    @PostMapping
    public void add(@RequestBody List<String> messages) throws Exception {
        CurrentUser.requireEmployee();
        knowledgeService.add(messages);
    }

    @DeleteMapping("/{id}")
    public void delete(@PathVariable String id) {
        CurrentUser.requireEmployee();
        knowledgeService.delete(id);
    }
}
