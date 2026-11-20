package com.tjxt.tjtrade.Service.Impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.BizIllegalException;
import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.StringUtils;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Client.CourseGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.Course.CourseFullInfoDTO;
import com.tjxt.tjmicroservice.Model.Dto.Course.CourseSimpleInfoDTO;
import com.tjxt.tjmicroservice.Constants.CourseStatus;
import com.tjxt.tjtrade.Config.TradeProperties;
import com.tjxt.tjtrade.Entity.Cart;
import com.tjxt.tjtrade.Mapper.CartMapper;
import com.tjxt.tjtrade.Model.Vo.CartVO;
import com.tjxt.tjtrade.Service.ICartService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.tjxt.tjtrade.Constants.TradeErrorInfo.CARTS_FULL;
import static com.tjxt.tjtrade.Constants.TradeErrorInfo.COURSE_EXPIRED;
import static com.tjxt.tjtrade.Constants.TradeErrorInfo.COURSE_NOT_EXISTS;

/**
 * <p>
 * 购物车条目信息（购物车中的课程）服务实现类
 * </p>
 *
 * <p>老项目用 Feign 的 {@code CourseClient}，这里换成 {@link CourseGrpcClient}：
 * gRPC 客户端在调用失败时降级返回 {@code null}/{@code 空集合}，因此下面每一处远程结果都做了判空。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CartServiceImpl extends ServiceImpl<CartMapper, Cart> implements ICartService {

    private final CourseGrpcClient courseClient;
    private final TradeProperties tradeProperties;

    @Override
    public void addCourse2Cart(Long courseId) {
        Long userId = UserContext.getUser();
        log.debug("加入购物车请求：用户：{}，课程：{}", userId, courseId);
        // 1.查询该课程是否已经在购物车（幂等：已在则直接返回）
        if (checkCourseExists(courseId, userId)) {
            return;
        }
        // 2.查询购物车中课程是否超出上限
        checkCartsFull(userId);

        // 3.根据id查询课程信息（gRPC 失败时返回 null）
        CourseFullInfoDTO courseInfo = courseClient.getCourseInfoById(courseId, false, false);
        // 4.判断是否为空
        if (courseInfo == null) {
            throw new BadRequestException(COURSE_NOT_EXISTS);
        }
        // 5.判断是否过期（purchaseEndTime 允许为空，为空视为不限购期）
        if (courseInfo.getPurchaseEndTime() != null
                && courseInfo.getPurchaseEndTime().isBefore(LocalDateTime.now())) {
            // 已经过期，无法购买
            throw new BadRequestException(COURSE_EXPIRED);
        }
        // 6.写入购物车（id 由雪花生成，cart 表主键无 AUTO_INCREMENT）
        Cart cart = new Cart();
        cart.setId(IdWorker.getId());
        cart.setCourseId(courseId);
        cart.setCourseName(courseInfo.getName());
        cart.setUserId(userId);
        cart.setCoverUrl(courseInfo.getCoverUrl());
        cart.setPrice(courseInfo.getPrice());
        save(cart);
        log.debug("加入购物车成功！用户：{}，课程：{}", userId, courseId);
    }

    /** 购物车容量上限校验（阈值来自 tj.trade.max-course-amount，默认 10） */
    private void checkCartsFull(Long userId) {
        int count = Math.toIntExact(lambdaQuery().eq(Cart::getUserId, userId).count());
        if (count >= tradeProperties.getMaxCourseAmount()) {
            throw new BizIllegalException(
                    StringUtils.format(CARTS_FULL, tradeProperties.getMaxCourseAmount()));
        }
    }

    /** 该课程是否已在本人购物车 */
    private boolean checkCourseExists(Long courseId, Long userId) {
        return lambdaQuery()
                .eq(Cart::getUserId, userId)
                .eq(Cart::getCourseId, courseId)
                .count() > 0;
    }

    @Override
    public List<CartVO> getMyCarts() {
        // 1.获取用户
        Long userId = UserContext.getUser();
        // 2.查询我的购物车
        List<Cart> carts = lambdaQuery().eq(Cart::getUserId, userId).list();
        if (CollUtils.isEmpty(carts)) {
            return CollUtils.emptyList();
        }
        // 3.查询购物车中的课程（gRPC 失败时返回空集合）
        List<Long> courseIds = carts.stream().map(Cart::getCourseId).collect(Collectors.toList());
        List<CourseSimpleInfoDTO> courseSimpleInfos = courseClient.getSimpleInfoList(courseIds);
        if (CollUtils.isEmpty(courseSimpleInfos)) {
            log.warn("查询购物车中的课程信息为空，courseIds={}", courseIds);
        }
        Map<Long, CourseSimpleInfoDTO> map = CollUtils.isEmpty(courseSimpleInfos)
                ? Map.of()
                : courseSimpleInfos.stream()
                        .collect(Collectors.toMap(CourseSimpleInfoDTO::getId, c -> c, (a, b) -> a));

        // 4.组织 vo
        List<CartVO> list = new ArrayList<>(carts.size());
        for (Cart cart : carts) {
            // 4.1.转换VO
            CartVO vo = BeanUtils.toBean(cart, CartVO.class);
            list.add(vo);
            // 4.2.获取最新的课程信息（可能查不到，需判空）
            CourseSimpleInfoDTO info = map.get(cart.getCourseId());
            if (info == null) {
                vo.setNowPrice(cart.getPrice());
                vo.setExpired(true);
                continue;
            }
            if (StringUtils.isNotBlank(info.getName())) {
                vo.setCourseName(info.getName());
            }
            if (StringUtils.isNotBlank(info.getCoverUrl())) {
                vo.setCoverUrl(info.getCoverUrl());
            }
            vo.setNowPrice(info.getPrice());
            vo.setCourseValidDate(info.getPurchaseEndTime());
            vo.setExpired(!CourseStatus.SHELF.equalsValue(info.getStatus())
                    || (info.getPurchaseEndTime() != null
                        && !info.getPurchaseEndTime().isAfter(LocalDateTime.now())));
        }
        // 5.排序：未过期的在前，同组内新加入的（id 大）在前
        // 注意：老项目写的是 comparing(expired).reversed().thenComparingLong(id).reversed()，
        // 两次 reversed 互相抵消，净效果就是"expired 升序（false 在前）+ id 降序"，这里直接写成净效果。
        Comparator<CartVO> comparator = Comparator.comparing(
                CartVO::getExpired, Comparator.nullsLast(Boolean::compareTo));
        comparator = comparator.thenComparing(
                CartVO::getId, Comparator.nullsLast(Comparator.<Long>reverseOrder()));
        return list.stream().sorted(comparator).collect(Collectors.toList());
    }

    @Override
    public void deleteCartById(Long id) {
        // 1.获取用户
        Long userId = UserContext.getUser();
        // 2.删除（带 userId 条件，防止删他人购物车）
        remove(new LambdaQueryWrapper<Cart>()
                .eq(Cart::getId, id)
                .eq(Cart::getUserId, userId)
        );
    }

    @Override
    public void deleteCartByIds(List<Long> ids) {
        if (CollUtils.isEmpty(ids)) {
            return;
        }
        Long userId = UserContext.getUser();
        remove(new LambdaQueryWrapper<Cart>()
                .eq(Cart::getUserId, userId)
                .in(Cart::getId, ids)
        );
    }

    @Override
    public void deleteCartByUserAndCourseIds(Long userId, List<Long> courseIds) {
        log.debug("尝试从购物车删除用户已购买的课程，用户id：{}，课程id：{}", userId, courseIds);
        try {
            if (CollUtils.isEmpty(courseIds) || userId == null) {
                return;
            }
            remove(new LambdaQueryWrapper<Cart>()
                    .eq(Cart::getUserId, userId)
                    .in(Cart::getCourseId, courseIds)
            );
        } catch (Exception e) {
            // 清购物车是下单的附属动作，失败不能影响主流程（与老项目一致）
            log.error("从购物车删除用户已购买的课程发生异常，用户id：{}，课程id：{}", userId, courseIds, e);
        }
    }
}
