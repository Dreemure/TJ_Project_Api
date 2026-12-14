package com.tjxt.tjtrade.Controller;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjmicroservice.Model.Dto.Course.CoursePurchaseInfoDTO;
import com.tjxt.tjtrade.Model.Query.OrderDetailPageQuery;
import com.tjxt.tjtrade.Model.Vo.OrderDetailAdminVO;
import com.tjxt.tjtrade.Model.Vo.OrderDetailPageVO;
import com.tjxt.tjtrade.Model.Vo.OrderDetailStatsVO;
import com.tjxt.tjtrade.Service.IOrderDetailService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * <p>
 * 订单明细 前端控制器
 * </p>
 * <p>移植自老项目 {@code com.tianji.trade.controller.OrderDetailController}，路径加 {@code /v2} 前缀。
 * 这里的 {@code /course/{id}}、{@code /enrollNum}、{@code /enrollCourse}、{@code /purchaseInfo}
 * 就是 gRPC TradeService 四个 RPC 的 REST 等价物（老项目 {@code TradeClient} 的 4 个 Feign 方法）。</p>
 */
@Tag(name = "订单明细相关接口", description = "订单明细分页、课程购买校验与统计")
@RestController
@RequestMapping("/v2/order-details")
@RequiredArgsConstructor
public class OrderDetailController {

    private final IOrderDetailService detailService;

    /**
     * 分页查询订单明细
     *
     * @param pageQuery 分页和筛选条件
     * @return 订单明细分页结果
     */
    @Operation(summary = "分页查询订单明细")
    @GetMapping("/page")
    @PreAuthorize("hasAuthority('order:view')")
    public PageDTO<OrderDetailPageVO> queryDetailForPage(OrderDetailPageQuery pageQuery) {
        return detailService.queryDetailForPage(pageQuery);
    }

    /**
     * 管理端订单金额汇总统计（顶部统计卡片，单位：分）。
     *
     * @return 订单汇总统计
     */
    @Operation(summary = "订单金额汇总统计")
    @GetMapping("/stats")
    @PreAuthorize("hasAuthority('order:view')")
    public OrderDetailStatsVO queryOrderStats() {
        return detailService.queryOrderStats();
    }

    /**
     * 根据订单明细id获取详细信息
     *
     * @param id 订单明细id
     * @return 订单明细管理端
     */
    @Operation(summary = "根据订单明细id获取详细信息")
    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('order:view')")
    public OrderDetailAdminVO queryOrdersDetailProgress(
            @Parameter(description = "订单明细id") @PathVariable("id") Long id) {
        return detailService.queryOrdersDetailProgress(id);
    }

    /**
     * 校验课程是否购买，是否过期（= gRPC CheckMyLesson）
     *
     * @param courseId 课程 ID
     * @return 满足该校验条件时为 {@code true}
     */
    @Operation(summary = "校验课程是否购买，是否过期")
    @GetMapping("/course/{id}")
    public Boolean checkCourseOrderInfo(@PathVariable("id") Long courseId) {
        return detailService.checkCourseOrderInfo(courseId);
    }

    /**
     * 统计课程报名人数（= gRPC CountEnrollNumOfCourse）
     *
     * @param courseIdList 传入的课程 ID列表
     * @return 本次操作汇总得到的键值结果
     */
    @Operation(summary = "统计课程报名人数")
    @GetMapping("/enrollNum")
    public Map<Long, Integer> countEnrollNumOfCourse(@RequestParam("courseIdList") List<Long> courseIdList) {
        return detailService.countEnrollNumOfCourse(courseIdList);
    }

    /**
     * 统计学生报名课程数量（= gRPC CountEnrollCourseOfStudent，tj-user 学员分页在用）
     *
     * @param studentIds student ID 集合
     * @return 本次操作汇总得到的键值结果
     */
    @Operation(summary = "统计学生报名课程数量")
    @GetMapping("/enrollCourse")
    public Map<Long, Integer> countEnrollCourseOfStudent(@RequestParam("studentIds") List<Long> studentIds) {
        return detailService.countEnrollCourseOfStudent(studentIds);
    }

    /**
     * 课程购买统计（= gRPC GetPurchaseInfoOfCourse）
     *
     * @param courseId 课程 ID
     * @return 课程购买信息
     */
    @Operation(summary = "获取课程的购买统计信息")
    @GetMapping("purchaseInfo")
    public CoursePurchaseInfoDTO getPurchaseInfoOfCourse(@RequestParam("courseId") Long courseId) {
        return detailService.getPurchaseInfoOfCourse(courseId);
    }
}
