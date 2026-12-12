package com.tjxt.tjpromotion.Controller;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjpromotion.Model.Dto.CouponFormDTO;
import com.tjxt.tjpromotion.Model.Dto.CouponIssueFormDTO;
import com.tjxt.tjpromotion.Model.Query.CouponQuery;
import com.tjxt.tjpromotion.Model.Vo.CouponDetailVO;
import com.tjxt.tjpromotion.Model.Vo.CouponPageVO;
import com.tjxt.tjpromotion.Model.Vo.CouponVO;
import com.tjxt.tjpromotion.Service.ICouponService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * <p>
 * 优惠券的规则信息 控制器（管理端）
 * </p>
 * <p>路径前缀与 tj-user 对齐：网关路由是 {@code /promotion/**} 且 {@code StripPrefix=1}，
 * 所以服务内的 {@code /v2/coupons} 对应网关上的 {@code /promotion/v2/coupons}。</p>
 * <p>返回值一律给裸类型（{@code void}/{@code PageDTO}/{@code VO}），由 tj-common 的
 * {@code WrapperResponseBodyAdvice} 统一包成 {@code R<T>}，不要再手写 {@code R.ok(...)}。</p>
 */
@Tag(name = "优惠券管理接口", description = "优惠券配置、发放与查询")
@RestController
@RequestMapping("/v2/coupons")
@RequiredArgsConstructor
public class CouponController {

    private final ICouponService couponService;

    /**
     * 新增优惠券接口。
     *
     * @param dto 提交的优惠券表单信息
     */
    @PreAuthorize("hasAuthority('promotion:manage')") // 原：@PreAuthorize("hasRole('STAFF')")
    @Operation(summary = "新增优惠券接口")
    @PostMapping
    public void saveCoupon(@Valid @RequestBody CouponFormDTO dto) {
        couponService.saveCoupon(dto);
    }

    /**
     * 分页查询优惠券接口。
     *
     * @param query 本次查询使用的筛选条件
     * @return 优惠券分页的分页结果
     */
    @Operation(summary = "分页查询优惠券接口")
    @GetMapping("/page")
    public PageDTO<CouponPageVO> queryCouponByPage(CouponQuery query) {
        return couponService.queryCouponByPage(query);
    }

    /**
     * 根据id查询优惠券接口。
     *
     * @param id 优惠券id
     * @return 优惠券明细
     */
    @Operation(summary = "根据id查询优惠券接口")
    @GetMapping("/{id}")
    public CouponDetailVO queryCouponById(
            @Parameter(name = "id", description = "优惠券id", in = ParameterIn.PATH)
            @PathVariable("id") Long id) {
        return couponService.queryCouponById(id);
    }

    /**
     * 发放优惠券接口。
     *
     * @param dto 提交的优惠券发放表单信息
     */
    @PreAuthorize("hasAuthority('promotion:manage')") // 原：@PreAuthorize("hasRole('STAFF')")
    @Operation(summary = "发放优惠券接口")
    @PutMapping("/{id}/issue")
    public void beginIssue(@Valid @RequestBody CouponIssueFormDTO dto) {
        couponService.beginIssue(dto);
    }

    /**
     * 暂停发放优惠券接口。
     *
     * @param id 优惠券id
     */
    @PreAuthorize("hasAuthority('promotion:manage')") // 原：@PreAuthorize("hasRole('STAFF')")
    @Operation(summary = "暂停发放优惠券接口")
    @PutMapping("/{id}/pause")
    public void pauseIssue(
            @Parameter(name = "id", description = "优惠券id", in = ParameterIn.PATH)
            @PathVariable("id") Long id) {
        couponService.pauseIssue(id);
    }

    /**
     * 查询发放中的优惠券列表。
     *
     * @return 优惠券列表
     */
    @Operation(summary = "查询发放中的优惠券列表")
    @GetMapping("/list")
    public List<CouponVO> queryIssuingCoupons() {
        return couponService.queryIssuingCoupons();
    }

    /**
     * 删除优惠券。
     *
     * @param id 优惠券id
     */
    @PreAuthorize("hasAuthority('promotion:manage')") // 原：@PreAuthorize("hasRole('STAFF')")
    @Operation(summary = "删除优惠券")
    @DeleteMapping("/{id}")
    public void deleteById(
            @Parameter(name = "id", description = "优惠券id", in = ParameterIn.PATH)
            @PathVariable("id") Long id) {
        couponService.deleteById(id);
    }
}
