package com.tjxt.payservice.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.paydomain.Model.Dto.RefundApplyDTO;
import com.tjxt.paydomain.Model.Dto.RefundResultDTO;
import com.tjxt.payservice.Entity.RefundOrder;
import com.tjxt.payservice.Third.Model.RefundStatus;
import com.tjxt.tjcommon.Model.Dto.PageDTO;

/**
 * <p>
 * 退款订单 服务类
 * </p>
 *
 * <p>迁移自老项目 {@code com.tianji.pay.service.IRefundOrderService}，方法集 1:1。</p>
 */
public interface IRefundOrderService extends IService<RefundOrder> {

    /**
     * 申请退款。
     *
     * @param refundApplyDTO 退款参数
     * @return 退款结果；若已有退款在执行中，返回"退款中"
     */
    RefundResultDTO applyRefund(RefundApplyDTO refundApplyDTO);

    /**
     * 查询退款结果（对外契约）。退款状态未知时会向第三方回查并回写。
     *
     * @param bizRefundOrderId 业务端子订单id
     * @return 退款结果；查不到退款单时返回 null
     */
    RefundResultDTO queryRefundResult(Long bizRefundOrderId);

    /**
     * 按退款单号查询退款单（第三方退款回调的入口查询）。
     *
     * @param refundOrderNo 退款单号
     * @return 退款单；不存在时返回 null
     */
    RefundOrder queryByRefundOrderNo(Long refundOrderNo);

    /**
     * 退款回调专用：带旧状态条件更新退款单状态，退款成功时同事务写入 outbox 事件。
     * <p>从 {@code NotifyServiceImpl#checkRefundData} 内联的 lambdaUpdate 迁出，
     * 目的是让「状态更新 + pay.refund.success 事件」落在同一事务里
     * （回调方经 Spring 代理调用，{@code @Transactional} 生效）。</p>
     *
     * @param refundOrder 回调前查到的退款单（用它的 id 与旧状态做乐观锁）
     * @param status      归一化后的退款状态
     * @param channel     退款渠道，可为 null（为 null 时不覆盖原渠道，与老逻辑一致）
     * @return 本次条件更新是否成功；false 表示重复通知/并发已被处理
     */
    boolean markRefundStatusFromNotify(RefundOrder refundOrder, RefundStatus status, String channel);

    /**
     * 分页查询"退款中/结果未知"的退款单（供定时对账任务使用）。
     *
     * @param pageNo 页码（从 1 开始）
     * @param size   每页条数
     * @return 分页结果
     */
    PageDTO<RefundOrder> queryRefundingOrderByPage(int pageNo, int size);

    /**
     * 查询已出结果但业务事件尚未确认发送的退款单，供补偿任务重投。
     *
     * @param pageNo 要查询的页码
     * @param size 待处理的条目数
     * @return 退款订单的分页结果
     */
    PageDTO<RefundOrder> queryNotifyPendingByPage(int pageNo, int size);

    /**
     * 记录退款事件已发送到 RabbitMQ。
     *
     * @param id 退款订单 ID
     * @return 本次条件判断的结果
     */
    boolean markNotifyDelivered(Long id);

    /**
     * 记录退款事件发送失败并增加重试次数。
     *
     * @param id 退款订单 ID
     * @return 本次条件判断的结果
     */
    boolean markNotifyFailed(Long id);

    /**
     * 重发退款状态事件。
     *
     * @param refundOrder 传入的退款订单
     */
    void retryNotify(RefundOrder refundOrder);

    /**
     * 对账单个退款单：查询渠道退款状态，状态变化则回写并发 MQ。
     *
     * @param refundOrder 待对账的退款单
     */
    void checkRefundOrder(RefundOrder refundOrder);

    /**
     * 查询退款详情（含渠道流水信息）。
     * <p>老项目的 Controller 里这个接口是注释掉的，本次同样不对外暴露，
     * 仅作为服务能力保留。</p>
     *
     * @param bizRefundOrderId 业务端子订单id
     * @return 退款详情
     */
    RefundResultDTO queryRefundDetail(Long bizRefundOrderId);
}
