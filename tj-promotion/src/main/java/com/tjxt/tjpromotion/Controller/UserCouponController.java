package com.tjxt.tjpromotion.Controller;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjmicroservice.Model.Dto.Promotion.CouponDiscountDTO;
import com.tjxt.tjmicroservice.Model.Dto.Promotion.OrderCouponDTO;
import com.tjxt.tjmicroservice.Model.Dto.Promotion.OrderCourseDTO;
import com.tjxt.tjpromotion.Model.Query.UserCouponQuery;
import com.tjxt.tjpromotion.Model.Vo.CouponVO;
import com.tjxt.tjpromotion.Service.IDiscountService;
import com.tjxt.tjpromotion.Service.IUserCouponService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * <p>
 * 用户领取优惠券的记录，是真正使用的优惠券信息 控制器（用户端）
 * </p>
 *
 * <p><b>与 gRPC 的分工</b>：这里的 {@code /available}、{@code /discount}、{@code /use}、
 * {@code /refund}、{@code /rules} 五个接口与 gRPC {@code PromotionService} 的 5 个 RPC
 * 是同一批业务的不同入口（老项目里它们是 Feign 契约），逻辑全部落在 Service，两条入口不会跑出两套口径。</p>
 *
 * <p>路径前缀 {@code /v2/user-coupons} + 网关 {@code /promotion/**}（StripPrefix=1）。</p>
 */
@Tag(name = "用户优惠券接口", description = "领券、兑换、我的优惠券与优惠计算")
@RestController
@RequestMapping("/v2/user-coupons")
@RequiredArgsConstructor
public class UserCouponController {

    private final IUserCouponService userCouponService;

    private final IDiscountService discountService;

    @Operation(summary = "领取优惠券接口")
    @PostMapping("/{couponId}/receive")
    public void receiveCoupon(
            @Parameter(name = "couponId", description = "优惠券id") @PathVariable("couponId") Long couponId) {
        userCouponService.receiveCoupon(couponId);
    }

    @Operation(summary = "兑换码兑换优惠券接口")
    @PostMapping("/{code}/exchange")
    public void exchangeCoupon(
            @Parameter(name = "code", description = "兑换码") @PathVariable("code") String code) {
        userCouponService.exchangeCoupon(code);
    }

    @Operation(summary = "分页查询我的优惠券接口")
    @GetMapping("/page")
    public PageDTO<CouponVO> queryMyCouponPage(UserCouponQuery query) {
        return userCouponService.queryMyCouponPage(query);
    }

    @Operation(summary = "查询我的优惠券可用方案")
    @PostMapping("/available")
    public List<CouponDiscountDTO> findDiscountSolution(@RequestBody List<OrderCourseDTO> orderCourses) {
        // HTTP 入口不带券id与规则串：Service 会用当前登录用户的所有未使用券（老项目行为）
        return discountService.findDiscountSolution(null, null, orderCourses);
    }

    @Operation(summary = "根据券方案计算订单优惠明细")
    @PostMapping("/discount")
    public CouponDiscountDTO queryDiscountDetailByOrder(@RequestBody OrderCouponDTO orderCouponDTO) {
        // HTTP 入口沿用老契约的请求体（userCouponIds + courseList，没有规则串）：
        // 券的折扣参数以数据库为准，规则串只是 gRPC 入口上的补充信息，传 null 即可
        return discountService.queryDiscountDetailByOrder(
                orderCouponDTO.getUserCouponIds(), null, orderCouponDTO.getCourseList());
    }

    @Operation(summary = "核销指定优惠券")
    @PutMapping("/use")
    public void writeOffCoupon(
            @Parameter(name = "couponIds", description = "用户优惠券id集合")
            @RequestParam("couponIds") List<Long> userCouponIds) {
        userCouponService.writeOffCoupon(userCouponIds);
    }

    @Operation(summary = "退还指定优惠券")
    @PutMapping("/refund")
    public void refundCoupon(
            @Parameter(name = "couponIds", description = "用户优惠券id集合")
            @RequestParam("couponIds") List<Long> userCouponIds) {
        userCouponService.refundCoupon(userCouponIds);
    }

    @Operation(summary = "查询优惠券规则")
    @GetMapping("/rules")
    public List<String> queryDiscountRules(
            @Parameter(name = "couponIds", description = "用户优惠券id集合")
            @RequestParam("couponIds") List<Long> userCouponIds) {
        return userCouponService.queryDiscountRules(userCouponIds);
    }
}
