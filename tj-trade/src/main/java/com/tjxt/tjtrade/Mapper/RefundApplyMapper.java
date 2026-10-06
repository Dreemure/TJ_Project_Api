package com.tjxt.tjtrade.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjtrade.Entity.RefundApply;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * <p>
 * 退款申请 Mapper 接口
 * </p>
 */
@Mapper
public interface RefundApplyMapper extends BaseMapper<RefundApply> {

    /**
     * 取一条待审批（status=1）的退款申请 id，供管理端"下一单审批"使用。
     *
     * @return 退款申请id；没有待审批记录时返回 null
     */
    @Select("SELECT id FROM refund_apply WHERE status = 1 LIMIT 1")
    Long nextRefundApplyToApprove();

    /**
     * 按订单明细id倒序查询该明细下的全部退款申请（最新的一条在最前面）。
     * <p>SQL 见 {@code resources/mapper/RefundApplyMapper.xml}。</p>
     *
     * @param detailId 订单明细id
     * @return 退款申请列表（按 id 倒序）
     */
    List<RefundApply> queryByDetailId(@Param("detailId") Long detailId);
}
