package com.tjxt.payservice.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.paydomain.Model.Dto.PayApplyDTO;
import com.tjxt.paydomain.Model.Dto.PayResultDTO;
import com.tjxt.payservice.Entity.PayOrder;
import com.tjxt.payservice.Third.Model.PrepayResponse;
import com.tjxt.tjcommon.Model.Dto.PageDTO;

import java.time.LocalDateTime;

/**
 * <p>
 * 支付订单 服务类
 * </p>
 *
 * <p>迁移自老项目 {@code com.tianji.pay.service.IPayOrderService}，方法集、参数、返回类型 1:1
 * （gRPC 层与 Controller 层都依赖这个签名）。</p>
 *
 * <p>注意 {@link IService} 在新版本 MyBatis-Plus 里的包名是
 * {@code com.baomidou.mybatisplus.spring.service.IService}（3.5.x 起从
 * {@code extension.service} 迁出），与老项目不同。</p>
 */
public interface IPayOrderService extends IService<PayOrder> {

    /**
     * 申请支付单（扫码支付），返回用于生成二维码的支付链接。
     *
     * @param payApplyDTO 支付申请参数
     * @return 支付链接；若已有支付链接则直接复用
     */
    String applyPayOrder(PayApplyDTO payApplyDTO);

    /**
     * 申请小程序支付（JSAPI），返回小程序端调起支付面板所需的参数。
     *
     * <p>与 {@link #applyPayOrder} 是**两条独立路径**，互不影响：
     * 前者是既有的扫码支付（NATIVE），被管理端/用户端使用，
     * 本方法仅服务小程序端，走 {@code trade_type=JSAPI}。
     *
     * <p>返回的是"二次签名"后的参数（prepayId / nonceStr / timeStamp / signType / paySign），
     * 不是支付链接 —— 前端的 {@code uni.requestPayment} 直接吃这组参数。
     *
     * @param payApplyDTO 支付申请参数（与扫码支付共用 domain DTO，不新增领域对象）
     * @param openId      用户在本小程序下的 openid
     * @return 预支付结果，成功时含小程序调起支付所需的参数
     */
    PrepayResponse applyMiniAppPayOrder(PayApplyDTO payApplyDTO, String openId);

    /**
     * 按业务订单号查询支付单（幂等关联键）。
     *
     * @param bizOrderNo 业务订单号
     * @return 支付单；不存在时返回 null
     */
    PayOrder queryByBizOrderNo(Long bizOrderNo);

    /**
     * 查询业务订单的支付结果（对外契约）。
     *
     * @param bizOrderId 业务订单id
     * @return 支付结果，status 只会是 1/2/3
     */
    PayResultDTO queryPayResult(Long bizOrderId);

    /**
     * 按支付单号查询支付单（第三方回调的入口查询）。
     *
     * @param payOrderNo 支付单号
     * @return 支付单；不存在时返回 null
     */
    PayOrder queryByPayOrderNo(Long payOrderNo);

    /**
     * 把支付单标记为支付成功（带乐观锁，重复调用只会成功一次）。
     *
     * @param id          支付单主键
     * @param successTime 支付成功时间
     * @return true 表示本次确实完成了状态扭转（即首次通知）
     */
    boolean markPayOrderSuccess(Long id, LocalDateTime successTime);

    /**
     * 分页查询"待支付"的支付单（供定时对账任务使用）。
     *
     * @param page 页码（从 1 开始）
     * @param size 每页条数
     * @return 分页结果
     */
    PageDTO<PayOrder> queryPayingOrderByPage(int page, int size);

    /**
     * 查询已支付但业务事件尚未确认发送的支付单，供补偿任务重投。
     *
     * @param page 分页参数或已查出的分页对象
     * @param size 待处理的条目数
     * @return 支付订单的分页结果
     */
    PageDTO<PayOrder> queryNotifyPendingByPage(int page, int size);

    /**
     * 记录支付成功事件已被 RabbitMQ 接收。
     *
     * @param id 支付订单 ID
     * @return 本次条件判断的结果
     */
    boolean markNotifyDelivered(Long id);

    /**
     * 记录支付事件发送失败并增加重试次数。
     *
     * @param id 支付订单 ID
     * @return 本次条件判断的结果
     */
    boolean markNotifyFailed(Long id);

    /**
     * 重发支付成功事件，发送结果由状态字段记录。
     *
     * @param payOrder 传入的支付订单
     */
    void retryNotify(PayOrder payOrder);

    /**
     * 对账单个支付单：超时关闭 / 查询渠道状态并回写、必要时发 MQ。
     *
     * @param payOrder 待对账的支付单
     */
    void checkPayOrder(PayOrder payOrder);
}
