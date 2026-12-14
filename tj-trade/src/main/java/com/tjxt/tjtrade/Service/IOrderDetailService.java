package com.tjxt.tjtrade.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjmicroservice.Model.Dto.Course.CoursePurchaseInfoDTO;
import com.tjxt.tjtrade.Entity.Order;
import com.tjxt.tjtrade.Entity.OrderDetail;
import com.tjxt.tjtrade.Entity.RefundApply;
import com.tjxt.tjtrade.Model.Query.OrderDetailPageQuery;
import com.tjxt.tjtrade.Model.Vo.OrderDetailAdminVO;
import com.tjxt.tjtrade.Model.Vo.OrderDetailPageVO;
import com.tjxt.tjtrade.Model.Vo.OrderDetailStatsVO;
import com.tjxt.tjtrade.Model.Vo.OrderProgressNodeVO;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * <p>
 * 订单明细 服务类
 * </p>
 *
 * <p><b>是 gRPC TradeService 的业务落点</b>：
 * {@link #countEnrollNumOfCourse}、{@link #countEnrollCourseOfStudent}、
 * {@link #checkCourseOrderInfo}、{@link #getPurchaseInfoOfCourse} 四个方法
 * 分别对应 4 个 RPC（CheckMyLesson 走的就是 {@code checkCourseOrderInfo}）。</p>
 */
public interface IOrderDetailService extends IService<OrderDetail> {

    /**
     * 按订单id批量把明细状态改为指定值
     *
     * @param orderId 订单 ID
     * @param status 目标或查询状态
     */
    void updateStatusByOrderId(Long orderId, Integer status);

    /**
     * 按订单id集合查询明细
     *
     * @param orderIds 订单 ID集合
     * @return 订单明细列表
     */
    List<OrderDetail> queryByOrderIds(List<Long> orderIds);

    /**
     * 按订单id查询明细
     *
     * @param orderId 订单 ID
     * @return 订单明细列表
     */
    List<OrderDetail> queryByOrderId(Long orderId);

    /**
     * 管理端分页查询订单明细
     *
     * @param pageQuery 分页和筛选条件
     * @return 订单明细分页结果
     */
    PageDTO<OrderDetailPageVO> queryDetailForPage(OrderDetailPageQuery pageQuery);

    /**
     * 管理端查询订单明细汇总统计（各状态金额，单位：分）。
     *
     * @return 订单汇总统计
     */
    OrderDetailStatsVO queryOrderStats();

    /**
     * 管理端：按明细id查询订单进度详情
     *
     * @param id 订单明细 ID
     * @return 订单明细管理端
     */
    OrderDetailAdminVO queryOrdersDetailProgress(Long id);

    /**
     * 组装订单进度节点（按时间升序、过滤空时间）
     *
     * @param order 传入的订单
     * @param refundApply 传入的退款申请
     * @return 订单进度节点列表
     */
    List<OrderProgressNodeVO> packageProgressNodes(Order order, RefundApply refundApply);

    /**
     * 支付成功后把该订单下所有明细置为已支付并写入课程过期时间
     *
     * @param id 订单明细 ID
     * @param payChannel 传入的支付渠道
     * @param successTime 传入的success时间
     */
    void markDetailSuccessByOrderId(Long id, String payChannel, LocalDateTime successTime);

    /**
     * 更新明细的退款状态
     *
     * @param orderDetailId 订单明细 ID
     * @param status 目标或查询状态
     */
    void updateRefundStatusById(Long orderDetailId, int status);

    /**
     * 查询订单中包含的课程id集合
     *
     * @param orderId 订单 ID
     * @return 课程的 ID 集合
     */
    List<Long> queryCourseIdsByOrderId(Long orderId);

    /**
     * 判断<b>当前登录用户</b>是否已购买（且未过期）指定课程。
     * <p>gRPC {@code CheckMyLesson} 的落点。用户id来自 gRPC 透传的 UserContext
     * （见 {@code UserRelayServerInterceptor}）。</p>
     * @param courseId 课程 ID
     * @return 满足该校验条件时为 {@code true}
     */
    Boolean checkCourseOrderInfo(Long courseId);

    /**
     * 批量统计课程的报名人数。
     * <p>gRPC {@code CountEnrollNumOfCourse} 的落点；返回 map 的 key 是课程id。
     * 注意：<b>没有报名的课程不会出现在 map 里</b>（SQL 是 GROUP BY，不是 LEFT JOIN）。</p>
     * @param courseIdList 传入的课程 ID列表
     * @return 本次操作汇总得到的键值结果
     */
    Map<Long, Integer> countEnrollNumOfCourse(List<Long> courseIdList);

    /**
     * 批量统计学员报名的课程数量。
     * <p>gRPC {@code CountEnrollCourseOfStudent} 的落点；<b>tj-user 学员分页正在调用</b>
     * （见 {@code StudentServiceImpl#queryStudentPage}），返回 map 的 key 是学员id；
     * 无报名记录的学员不在 map 中，调用方取不到是正常的。</p>
     * @param studentIds student ID 集合
     * @return 本次操作汇总得到的键值结果
     */
    Map<Long, Integer> countEnrollCourseOfStudent(List<Long> studentIds);

    /**
     * 统计课程的购买情况（报名人数、退款人数、实付总额）
     *
     * @param courseId 课程 ID
     * @return 课程购买信息
     */
    CoursePurchaseInfoDTO getPurchaseInfoOfCourse(Long courseId);
}
