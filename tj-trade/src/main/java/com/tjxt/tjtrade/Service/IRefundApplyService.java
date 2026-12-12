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

    /**
     * 按明细id倒序查询退款申请（最新在最前）
     *
     * @param id 退款申请 ID
     * @return 退款申请列表
     */
    List<RefundApply> queryByDetailId(Long id);

    /**
     * 学员/管理员发起退款申请
     *
     * @param refundFormDTO 调用方传入的退款表单数据
     */
    void applyRefund(RefundFormDTO refundFormDTO);

    /**
     * 管理端分页查询退款申请
     *
     * @param pageQuery 分页和筛选条件
     * @return 退款申请分页结果
     */
    PageDTO<RefundApplyPageVO> queryRefundApplyByPage(RefundApplyPageQuery pageQuery);

    /**
     * 按退款id查询详情
     *
     * @param id 退款申请 ID
     * @return 退款申请
     */
    RefundApplyVO queryRefundDetailById(Long id);

    /**
     * 取一条待审批的退款申请详情
     *
     * @return 退款申请
     */
    RefundApplyVO nextRefundApplyToApprove();

    /**
     * 审批退款申请（同意后异步发起退款）
     *
     * @param approveDTO 调用方传入的审批表单数据
     */
    void approveRefundApply(ApproveFormDTO approveDTO);

    /**
     * 取消退款申请
     *
     * @param cancelDTO 调用方传入的退款取消数据
     */
    void cancelRefundApply(RefundCancelDTO cancelDTO);

    /**
     * 按订单明细id查询最近一次退款详情
     *
     * @param id 退款申请 ID
     * @return 退款申请
     */
    RefundApplyVO queryRefundDetailByDetailId(Long id);

    /**
     * 学员按子订单查询自己的最近一次退款详情：不属于自己的申请按"不存在"处理。
     *
     * @param detailId 子订单 ID
     * @return 退款申请详情
     */
    RefundApplyVO queryMyRefundDetailByDetailId(Long detailId);

    /**
     * 退款结果回调：写状态、明细状态，成功后发"退款成功"MQ 通知退课
     *
     * @param refundResult 调用方传入的退款结果数据
     */
    void handleRefundResult(RefundResultDTO refundResult);

    /**
     * PowerJob 分片拉取"同意退款"但尚未完成的申请
     *
     * @param page 分页参数或已查出的分页对象
     * @param size 待处理的条目数
     * @return 退款申请列表
     */
    List<RefundApply> queryApplyToSend(int page, int size);

    /**
     * 向支付服务发起退款请求并处理结果
     *
     * @param refundApply 传入的退款申请
     */
    void sendRefundRequest(RefundApply refundApply);

    /**
     * 检查退款单是否已结束；未结束则主动查询一次支付服务
     *
     * @param refundApply 传入的退款申请
     * @return 满足该校验条件时为 {@code true}
     */
    boolean checkRefundStatus(RefundApply refundApply);
}
