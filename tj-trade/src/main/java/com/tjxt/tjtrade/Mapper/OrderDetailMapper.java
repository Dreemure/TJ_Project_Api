package com.tjxt.tjtrade.Mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjtrade.Entity.OrderDetail;
import com.tjxt.tjtrade.Model.Vo.OrderDetailStatsVO;
import com.tjxt.tjmicroservice.Model.Dto.IdAndNumDTO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * <p>
 * 订单明细 Mapper 接口
 * </p>
 *
 * <p><b>本接口是 gRPC TradeService 的数据来源</b>：{@code countEnrollNumOfCourse} /
 * {@code countEnrollCourseOfStudent} 两条分组统计 SQL 直接支撑
 * {@code CountEnrollNumOfCourse} / {@code CountEnrollCourseOfStudent} 两个 RPC
 * （tj-user 学员分页正在调用后者，见 {@code StudentServiceImpl#queryStudentPage}）。</p>
 */
@Mapper
public interface OrderDetailMapper extends BaseMapper<OrderDetail> {

    /**
     * 查询订单中包含的课程id集合。
     *
     * @param orderId 订单id
     * @return 课程id列表
     */
    @Select("SELECT course_id FROM order_detail WHERE order_id = #{orderId}")
    List<Long> queryCourseIdsByOrderId(@Param("orderId") Long orderId);

    /**
     * 按课程分组统计报名人数（id=课程id，num=人数）。
     * <p>SQL 见 {@code resources/mapper/OrderDetailMapper.xml}，条件由调用方通过
     * {@code ${ew.customSqlSegment}} 传入。</p>
     * @param wrapper 数据库查询条件
     * @return ID与num列表
     */
    List<IdAndNumDTO> countEnrollNumOfCourse(@Param("ew") QueryWrapper<OrderDetail> wrapper);

    /**
     * 按学员分组统计报名课程数（id=学员id，num=课程数）。
     * <p>SQL 见 {@code resources/mapper/OrderDetailMapper.xml}。</p>
     * @param wrapper 数据库查询条件
     * @return ID与num列表
     */
    List<IdAndNumDTO> countEnrollCourseOfStudent(@Param("ew") QueryWrapper<OrderDetail> wrapper);

    /**
     * 统计某课程的实付总额（单位分）。
     * <p>与老项目有一处<b>有意</b>差异：返回类型由 {@code int} 改为 {@link Integer}。
     * 老写法在"该课程一条明细都没有"时 {@code SUM()} 返回 NULL，拆箱直接 NPE；
     * 改成包装类型后由 Service 层兜底为 0。</p>
     * @param courseId 课程ID
     * @return real支付amount的统计值
     */
    @Select("SELECT SUM(real_pay_amount) FROM order_detail WHERE course_id = #{courseId}")
    Integer countRealPayAmountByCourseId(@Param("courseId") Long courseId);

    /**
     * 汇总管理端订单明细金额与笔数（单位：分）。
     *
     * @return 订单金额汇总
     */
    OrderDetailStatsVO selectOrderStats();
}
