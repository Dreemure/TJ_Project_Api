package com.tjxt.tjpromotion.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjpromotion.Entity.Coupon;
import com.tjxt.tjpromotion.Model.Dto.CouponFormDTO;
import com.tjxt.tjpromotion.Model.Dto.CouponIssueFormDTO;
import com.tjxt.tjpromotion.Model.Query.CouponQuery;
import com.tjxt.tjpromotion.Model.Vo.CouponDetailVO;
import com.tjxt.tjpromotion.Model.Vo.CouponPageVO;
import com.tjxt.tjpromotion.Model.Vo.CouponVO;

import java.util.List;

/**
 * <p>
 * 优惠券的规则信息 服务类
 * </p>
 * <p>覆盖优惠券的配置（新增/分页/详情/删除）、发放（立刻发放、定时发放、暂停）与用户端可领列表。
 * 新契约的 5 个 gRPC 入口都不走这里，但 {@link #beginIssueBatch} 是 PowerJob 发券任务的落点。</p>
 */
public interface ICouponService extends IService<Coupon> {

    /**
     * 新增优惠券（含限定范围）。
     *
     * @param dto 优惠券表单；{@code specific=true} 时必须带 scopes
     */
    void saveCoupon(CouponFormDTO dto);

    /**
     * 管理端分页查询优惠券。
     *
     * @param query 支持按 折扣类型/状态/名称 过滤，默认按创建时间倒序
     * @return 优惠券分页的分页结果
     */
    PageDTO<CouponPageVO> queryCouponByPage(CouponQuery query);

    /**
     * 发放优惠券：立刻发放（写缓存 + 可能生成兑换码）或预约发放（等到时间由定时任务发）。
     *
     * @param dto 发放表单（id 必填）
     */
    void beginIssue(CouponIssueFormDTO dto);

    /**
     * 查询当前用户可领取的优惠券列表（发放中 + 手动领取），并标注是否可领/是否已领。
     * @return 优惠券列表
     */
    List<CouponVO> queryIssuingCoupons();

    /**
     * 暂停发放。
     *
     * @param id 优惠券id
     */
    void pauseIssue(Long id);

    /**
     * 删除优惠券（仅"待发放"状态可删，连带删除限定范围）。
     *
     * @param id 优惠券id
     */
    void deleteById(Long id);

    /**
     * 查询优惠券详情（含限定范围的分类名，分类名经 SDK 的 CategoryCache 由课程服务提供）。
     *
     * @param id 优惠券id
     * @return 详情；查不到时返回 null
     */
    CouponDetailVO queryCouponById(Long id);

    /**
     * 批量把券置为"发放中"并写入 Redis 缓存。
     * <p>由定时任务调用：单张券的"立刻发放"走 {@link #beginIssue(CouponIssueFormDTO)}。</p>
     *
     * @param coupons 待发放的券（会原地改状态）
     */
    void beginIssueBatch(List<Coupon> coupons);

    /**
     * 定时任务入口：把"未开始"且已到发放时间的券批量发放。
     * <p>老项目 {@code CouponIssueTaskHandler} 用 xxl-job 的分片序号当页码；PowerJob 这里简化成
     * "取最早的一批"（每批 {@code size} 条，循环执行直到没有可发的券），语义等价且不依赖分片。</p>
     *
     * @param size 本批最多处理多少条
     * @return 实际发放的券数量
     */
    int beginIssueByTask(int size);
}
