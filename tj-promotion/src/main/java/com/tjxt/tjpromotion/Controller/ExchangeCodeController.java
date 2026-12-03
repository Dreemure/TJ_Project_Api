package com.tjxt.tjpromotion.Controller;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjpromotion.Model.Query.CodeQuery;
import com.tjxt.tjpromotion.Model.Vo.ExchangeCodeVO;
import com.tjxt.tjpromotion.Service.IExchangeCodeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * <p>
 * 兑换码 控制器
 * </p>
 * <p>路径前缀 {@code /v2/codes} + 网关 {@code /promotion/**}（StripPrefix=1）。</p>
 */
@Tag(name = "兑换码接口", description = "兑换码分页查询")
@RestController
@RequestMapping("/v2/codes")
@RequiredArgsConstructor
public class ExchangeCodeController {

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
}
