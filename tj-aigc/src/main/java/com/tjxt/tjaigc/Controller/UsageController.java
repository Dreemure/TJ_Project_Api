package com.tjxt.tjaigc.Controller;

import com.tjxt.tjaigc.Support.AiUsage;
import com.tjxt.tjaigc.Support.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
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

    /**
     * 查询个人近七天助手用量。
     *
     * @return 当前用户的近期用量记录
     */
    @Operation(summary = "查询个人近七天助手用量")
    @GetMapping
    public List<Map<String, Object>> recent() {
        return usage.recent(CurrentUser.id());
    }

    /**
     * 查询助手用量汇总。
     *
     * @return 服务统计的用量汇总项
     */
    @Operation(summary = "查询助手用量汇总")
    @GetMapping("/summary")
    public List<Map<String, Object>> summary() {
        CurrentUser.requireEmployee();
        return usage.totals();
    }

    /**
     * 查询被举报的助手回复。
     *
     * @return 已举报的回复记录
     */
    @Operation(summary = "查询被举报的助手回复")
    @GetMapping("/reports")
    public List<Map<String, Object>> reports() {
        CurrentUser.requireEmployee();
        return usage.reports();
    }
}
