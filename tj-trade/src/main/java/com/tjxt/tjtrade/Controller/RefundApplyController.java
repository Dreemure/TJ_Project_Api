package com.tjxt.tjtrade.Controller;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjtrade.Model.Dto.ApproveFormDTO;
import com.tjxt.tjtrade.Model.Dto.RefundCancelDTO;
import com.tjxt.tjtrade.Model.Dto.RefundFormDTO;
import com.tjxt.tjtrade.Model.Query.RefundApplyPageQuery;
import com.tjxt.tjtrade.Model.Vo.RefundApplyPageVO;
import com.tjxt.tjtrade.Model.Vo.RefundApplyVO;
import com.tjxt.tjtrade.Service.IRefundApplyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * <p>
 * 退款申请 前端控制器
 * </p>
 * <p>移植自老项目 {@code com.tianji.trade.controller.RefundApplyController}，路径加 {@code /v2} 前缀。</p>
 */
@Tag(name = "退款相关接口", description = "退款申请、审批、取消与查询")
@RestController
@RequestMapping("/v2/refund-apply")
@RequiredArgsConstructor
public class RefundApplyController {

    private final IRefundApplyService refundApplyService;

    /**
     * 退款申请
     *
     * @param refundFormDTO 调用方传入的退款表单数据
     */
    @Operation(summary = "退款申请")
    @PostMapping
    public void applyRefund(@Valid @RequestBody RefundFormDTO refundFormDTO) {
        refundApplyService.applyRefund(refundFormDTO);
    }

    /**
     * 审批退款申请
     *
     * @param approveDTO 调用方传入的审批表单数据
     */
    @Operation(summary = "审批退款申请")
    @PutMapping("/approval")
    @PreAuthorize("hasAuthority('refund:manage')")
    public void approveRefundApply(@Valid @RequestBody ApproveFormDTO approveDTO) {
        refundApplyService.approveRefundApply(approveDTO);
    }

    /**
     * 取消退款申请
     *
     * @param cancelDTO 调用方传入的退款取消数据
     */
    @Operation(summary = "取消退款申请")
    @PutMapping("/cancel")
    public void cancelRefundApply(@Valid @RequestBody RefundCancelDTO cancelDTO) {
        refundApplyService.cancelRefundApply(cancelDTO);
    }

    /**
     * 分页查询退款申请
     *
     * @param pageQuery 分页和筛选条件
     * @return 退款申请分页结果
     */
    @Operation(summary = "分页查询退款申请")
    @GetMapping("/page")
    @PreAuthorize("hasAuthority('refund:manage')")
    public PageDTO<RefundApplyPageVO> queryRefundApplyByPage(RefundApplyPageQuery pageQuery) {
        return refundApplyService.queryRefundApplyByPage(pageQuery);
    }

    /**
     * 根据id查询退款详情
     *
     * @param id 退款id
     * @return 退款申请
     */
    @Operation(summary = "根据id查询退款详情")
    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('refund:manage')")
    public RefundApplyVO queryRefundDetailById(
            @Parameter(description = "退款id") @PathVariable("id") Long id) {
        return refundApplyService.queryRefundDetailById(id);
    }

    /**
     * 根据子订单id查询退款详情
     *
     * @param detailId 子订单id
     * @return 退款申请
     */
    @Operation(summary = "根据子订单id查询退款详情")
    @GetMapping("/detail/{id}")
    public RefundApplyVO queryRefundDetailByDetailId(
            @Parameter(description = "子订单id") @PathVariable("id") Long detailId) {
        return refundApplyService.queryMyRefundDetailByDetailId(detailId);
    }

    /**
     * 查询下一个待审批的退款申请
     *
     * @return 退款申请
     */
    @Operation(summary = "查询下一个待审批的退款申请")
    @GetMapping("/next")
    @PreAuthorize("hasAuthority('refund:manage')")
    public RefundApplyVO nextRefundApplyToApprove() {
        return refundApplyService.nextRefundApplyToApprove();
    }
}
