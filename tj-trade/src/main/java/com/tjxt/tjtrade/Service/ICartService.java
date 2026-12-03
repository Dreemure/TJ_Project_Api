package com.tjxt.tjtrade.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjtrade.Entity.Cart;
import com.tjxt.tjtrade.Model.Vo.CartVO;

import java.util.List;

/**
 * <p>
 * 购物车条目信息（购物车中的课程）服务类
 * </p>
 */
public interface ICartService extends IService<Cart> {

    /**
     * 把课程加入当前登录用户的购物车（已存在则幂等返回）
     *
     * @param courseId 课程ID
     */
    void addCourse2Cart(Long courseId);

    /**
     * 查询当前登录用户的购物车（含最新课程价格与是否过期），已过期排后面
     *
     * @return 购物车列表
     */
    List<CartVO> getMyCarts();

    /**
     * 按条目id删除（限本人）
     *
     * @param id 购物车 ID
     */
    void deleteCartById(Long id);

    /**
     * 批量删除条目（限本人）
     *
     * @param ids 待处理的ID集合
     */
    void deleteCartByIds(List<Long> ids);

    /**
     * 下单成功后按"用户 + 课程id集合"清空购物车
     *
     * @param userId 用户ID
     * @param courseIds 课程ID集合
     */
    void deleteCartByUserAndCourseIds(Long userId, List<Long> courseIds);
}
