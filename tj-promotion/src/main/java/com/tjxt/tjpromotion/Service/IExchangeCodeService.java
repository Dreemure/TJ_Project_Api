package com.tjxt.tjpromotion.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjpromotion.Entity.Coupon;
import com.tjxt.tjpromotion.Entity.ExchangeCode;
import com.tjxt.tjpromotion.Model.Query.CodeQuery;
import com.tjxt.tjpromotion.Model.Vo.ExchangeCodeVO;

/**
 * <p>
 * 兑换码 服务类
 * </p>
 */
public interface IExchangeCodeService extends IService<ExchangeCode> {

    /**
     * 异步批量生成兑换码：Redis 自增出一段序列号区间，逐个生成兑换码后批量落库，
     * 并把"券id → 最大序列号"写进 ZSet（兑换时用它反查券id）。
     *
     * @param coupon 优惠券（取 id / totalNum / issueEndTime）
     */
    void asyncGenerateCode(Coupon coupon);

    /**
     * 设置/重置某序列号的"已兑换"标记位。
     *
     * @param serialNum 序列号
     * @param mark      true=已兑换
     * @return 该位原来的值（true 表示之前已被兑换）
     */
    boolean updateExchangeMark(long serialNum, boolean mark);

    /**
     * 分页查询兑换码。
     *
     * @param query 优惠券id 与 状态 必填
     * @return 兑换编码的分页结果
     */
    PageDTO<ExchangeCodeVO> queryCodePage(CodeQuery query);

    /**
     * 按序列号反查兑换目标（优惠券id）：取 score 大于等于该序列号的第一个券。
     *
     * @param serialNum 序列号
     * @return 优惠券id；查不到返回 null
     */
    Long exchangeTargetId(long serialNum);
}
