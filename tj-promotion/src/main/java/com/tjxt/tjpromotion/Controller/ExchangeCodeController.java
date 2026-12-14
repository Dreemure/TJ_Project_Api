package com.tjxt.tjpromotion.Controller;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjpromotion.Entity.ExchangeCode;
import com.tjxt.tjpromotion.Model.Query.CodeQuery;
import com.tjxt.tjpromotion.Model.Vo.ExchangeCodeVO;
import com.tjxt.tjpromotion.Service.IExchangeCodeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * <p>
 * 兑换码 控制器
 * </p>
 * <p>路径前缀 {@code /v2/codes} + 网关 {@code /promotion/**}（StripPrefix=1）。</p>
 */
@Tag(name = "兑换码接口", description = "兑换码分页查询与导出")
@RestController
@RequestMapping("/v2/codes")
@RequiredArgsConstructor
public class ExchangeCodeController {

    private static final DateTimeFormatter CSV_TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final IExchangeCodeService codeService;

    /**
     * 分页查询兑换码。
     *
     * @param query 本次查询使用的筛选条件
     * @return 兑换编码的分页结果
     */
    @Operation(summary = "分页查询兑换码")
    @GetMapping("/page")
    public PageDTO<ExchangeCodeVO> queryCodePage(@Valid CodeQuery query) {
        return codeService.queryCodePage(query);
    }

    /**
     * 导出优惠券兑换码（CSV，UTF-8 带 BOM 以便 Excel 直接打开）。
     *
     * @param couponId 优惠券 ID
     * @param status   可选，兑换码状态（1 待兑换 / 2 已兑换 / 3 已结束）
     * @param response HTTP 响应（直接写出字节流，不经过 JSON 信封包装）
     */
    @PreAuthorize("hasAuthority('promotion:manage')")
    @Operation(summary = "导出优惠券兑换码（CSV）")
    @GetMapping("/export")
    public void exportCodes(
            @Parameter(description = "优惠券id", required = true) @RequestParam("couponId") Long couponId,
            @Parameter(description = "可选，兑换码状态（1 待兑换 / 2 已兑换 / 3 已结束）")
            @RequestParam(value = "status", required = false) Integer status,
            HttpServletResponse response) throws IOException {
        List<ExchangeCode> codes = codeService.listCodesForExport(couponId, status);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("text/csv; charset=UTF-8");
        String fileName = "exchange-codes-" + couponId + ".csv";
        response.setHeader("Content-Disposition", "attachment; filename=\"" + fileName + "\"");

        PrintWriter writer = response.getWriter();
        // UTF-8 BOM：确保 Windows Excel 直接双击打开不乱码
        writer.write('\uFEFF');
        writer.println("序号,兑换码,状态,过期时间");
        for (ExchangeCode item : codes) {
            String id = item.getId() == null ? "" : String.valueOf(item.getId());
            String code = csvEscape(item.getCode());
            String statusDesc = item.getStatus() == null ? "" : csvEscape(item.getStatus().getDesc());
            String expiredTime = item.getExpiredTime() == null ? "" : CSV_TIME_FMT.format(item.getExpiredTime());
            writer.println(id + "," + code + "," + statusDesc + "," + expiredTime);
        }
        writer.flush();
    }

    private static String csvEscape(String value) {
        if (value == null) {
            return "";
        }
        String sanitized = value;
        if (!sanitized.isEmpty()) {
            char first = sanitized.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@') {
                sanitized = "'" + sanitized;
            }
        }
        if (sanitized.contains(",") || sanitized.contains("\"") || sanitized.contains("\n") || sanitized.contains("\r")) {
            return "\"" + sanitized.replace("\"", "\"\"") + "\"";
        }
        return sanitized;
    }
}
