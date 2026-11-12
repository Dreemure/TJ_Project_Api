package com.tjxt.tjaigc.Controller;

import com.tjxt.tjaigc.Support.AiUsage;
import com.tjxt.tjaigc.Support.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 查询最近七天的助手调用与模型用量。 */
@RestController
@RequestMapping("/usage")
@RequiredArgsConstructor
public class UsageController {
    private final AiUsage usage;

    @GetMapping
    public List<Map<String, Object>> recent() {
        return usage.recent(CurrentUser.id());
    }

    @GetMapping("/summary")
    public List<Map<String, Object>> summary() {
        CurrentUser.requireEmployee();
        return usage.totals();
    }

    @GetMapping("/reports")
    public List<Map<String, Object>> reports() {
        CurrentUser.requireEmployee();
        return usage.reports();
    }
}
