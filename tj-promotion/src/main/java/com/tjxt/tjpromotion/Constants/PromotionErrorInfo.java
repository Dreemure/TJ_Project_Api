package com.tjxt.tjpromotion.Constants;

/**
 * 优惠促销服务的业务提示文案。
 * <p>老项目把这些字符串硬编码在各 Service 里，移植时集中到这里，避免同一句话出现多个版本。
 * 通用文案（"请求参数不合法"等）取 {@code com.tjxt.tjcommon.Constants.ErrorInfo.Msg}，不在本接口重复定义。</p>
 */
public interface PromotionErrorInfo {

    /**
     * 集中定义促销使用的错误提示文案。
     */
    interface Msg {

        /* ==================== 优惠券配置 ==================== */

        /** 优惠券id查不到 */
        String COUPON_NOT_EXISTS = "优惠券不存在！";
        /** 只有"待发放"或"暂停"的券才能改发放信息 */
        String COUPON_STATUS_ERROR = "优惠券状态错误！";
        /** 限定了使用范围却没给 scopes */
        String COUPON_SCOPE_EMPTY = "限定范围不能为空";
        /** 删除/暂停时券不存在或不是"待发放" */
        String COUPON_NOT_EXISTS_OR_IN_USE = "优惠券不存在或者优惠券正在使用中";
        /** 暂停时被并发改过（日志用，不抛给前端） */
        String COUPON_PAUSE_REPEAT = "重复暂停优惠券";

        /* ==================== 领券 / 兑换 ==================== */

        /** 兑换码格式不合法（Base32 校验失败） */
        String INVALID_EXCHANGE_CODE = "无效兑换码";
        /** 发券时更新已发放数量失败（并发超发） */
        String COUPON_STOCK_NOT_ENOUGH = "优惠券库存不足！";
        /** 核销/退券时更新已使用数量失败 */
        String UPDATE_USED_NUM_FAILED = "更新优惠券使用数量失败！";
        /** 核销时用户券不属于当前用户、已被使用或已过期 */
        String COUPON_WRITE_OFF_FAILED = "优惠券不可核销，请刷新后重试";
        /** 领券/兑换时取不到登录用户（网关未透传用户信息） */
        String USER_NOT_LOGIN = "登录信息失效，请重新登录";
    }
}
