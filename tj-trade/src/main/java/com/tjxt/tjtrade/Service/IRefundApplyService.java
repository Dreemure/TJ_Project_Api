package com.tjxt.tjtrade.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.paydomain.Model.Dto.RefundResultDTO;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjtrade.Entity.RefundApply;
import com.tjxt.tjtrade.Model.Dto.ApproveFormDTO;
import com.tjxt.tjtrade.Model.Dto.RefundCancelDTO;
import com.tjxt.tjtrade.Model.Dto.RefundFormDTO;
import com.tjxt.tjtrade.Model.Query.RefundApplyPageQuery;
import com.tjxt.tjtrade.Model.Vo.RefundApplyPageVO;
import com.tjxt.tjtrade.Model.Vo.RefundApplyVO;

import java.util.List;

/**
 * <p>
 * 退款申请 服务类
 * </p>
 */
public interface IRefundApplyService extends IService<RefundApply> {

    /** 按明细id倒序查询退款申请（最新在最前） */
    List<RefundApply> queryByDetailId(Long id);

    /** 学员/管理员发起退款申请 */
    void applyRefund(RefundFormDTO refundFormDTO);

    /** 管理端分页查询退款申请 */
    PageDTO<RefundApplyPageVO> queryRefundApplyByPage(RefundApplyPageQuery pageQuery);

    /** 按退款id查询详情 */
    RefundApplyVO queryRefundDetailById(Long id);

    /** 取一条待审批的退款申请详情 */
    RefundApplyVO nextRefundApplyToApprove();

    /** 审批退款申请（同意后异步发起退款） */
    void approveRefundApply(ApproveFormDTO approveDTO);

    /** 取消退款申请 */
    void cancelRefundApply(RefundCancelDTO cancelDTO);

    /** 按订单明细id查询最近一次退款详情 */
    RefundApplyVO queryRefundDetailByDetailId(Long id);

    /** 退款结果回调：写状态、明细状态，成功后发"退款成功"MQ 通知退课 */
    void handleRefundResult(RefundResultDTO refundResult);

    /** PowerJob 分片拉取"同意退款"但尚未完成的申请 */
    List<RefundApply> queryApplyToSend(int page, int size);

    /** 向支付服务发起退款请求并处理结果 */
    void sendRefundRequest(RefundApply refundApply);

    /** 检查退款单是否已结束；未结束则主动查询一次支付服务 */
    boolean checkRefundStatus(RefundApply refundApply);
}
