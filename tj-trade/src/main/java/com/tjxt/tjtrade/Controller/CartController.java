package com.tjxt.tjtrade.Controller;

import com.tjxt.tjtrade.Model.Dto.CartsAddDTO;
import com.tjxt.tjtrade.Model.Vo.CartVO;
import com.tjxt.tjtrade.Service.ICartService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * <p>
 * 购物车条目（购物车中的课程）前端控制器
 * </p>
 * <p>移植自老项目 {@code com.tianji.trade.controller.CartController}：
 * 注解由 springfox 换成 springdoc，路径统一加 {@code /v2} 前缀，校验注解换成 jakarta。</p>
 */
@Tag(name = "购物车相关接口", description = "购物车的增删查")
@RestController
@RequestMapping("/v2/carts")
@RequiredArgsConstructor
public class CartController {

    private final ICartService cartService;

    /**
     * 添加课程到购物车（已存在则幂等）
     *
     * @param cartsAddDTO 调用方传入的cartsadd数据
     */
    @Operation(summary = "添加课程到购物车")
    @PostMapping
    public void addCourse2Cart(@Valid @RequestBody CartsAddDTO cartsAddDTO) {
        cartService.addCourse2Cart(cartsAddDTO.getCourseId());
    }

    /**
     * 获取购物车中的课程
     *
     * @return 购物车列表
     */
    @Operation(summary = "获取购物车中的课程")
    @GetMapping
    public List<CartVO> getMyCarts() {
        return cartService.getMyCarts();
    }

    /**
     * 删除指定的购物车条目
     *
     * @param id 购物车条目id
     */
    @Operation(summary = "删除指定的购物车条目")
    @DeleteMapping("/{id}")
    public void deleteCartById(@Parameter(description = "购物车条目id") @PathVariable("id") Long id) {
        cartService.deleteCartById(id);
    }

    /**
     * 批量删除购物车条目
     *
     * @param ids 购物车条目id集合
     */
    @Operation(summary = "批量删除购物车条目")
    @DeleteMapping
    public void deleteCartByIds(@Parameter(description = "购物车条目id集合") @RequestParam("ids") List<Long> ids) {
        cartService.deleteCartByIds(ids);
    }
}
