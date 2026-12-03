package com.tjxt.tjpromotion.Service.Impl;

import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Model.Dto.Promotion.CouponDiscountDTO;
import com.tjxt.tjmicroservice.Model.Dto.Promotion.OrderCourseDTO;
import com.tjxt.tjpromotion.Entity.Coupon;
import com.tjxt.tjpromotion.Entity.CouponScope;
import com.tjxt.tjpromotion.Enums.UserCouponStatus;
import com.tjxt.tjpromotion.Mapper.UserCouponMapper;
import com.tjxt.tjpromotion.Model.Dto.DiscountRuleDTO;
import com.tjxt.tjpromotion.Service.ICouponScopeService;
import com.tjxt.tjpromotion.Service.IDiscountService;
import com.tjxt.tjpromotion.Strategy.Discount.Discount;
import com.tjxt.tjpromotion.Strategy.Discount.DiscountStrategy;
import com.tjxt.tjpromotion.Utils.DiscountRuleCodec;
import com.tjxt.tjpromotion.Utils.PermuteUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * 优惠计算实现（老 {@code DiscountServiceImpl} 的等价物）。
 *
 * <p><b>算法完全照搬老项目</b>：初筛（订单总价 vs 券门槛）→ 细筛（券的限定范围 vs 课程三级分类）
 * → 全排列组合出所有用券方案 → 每个方案并行算优惠明细 → 按"优惠金额最大 + 用券最少"选最优解。
 * 唯一的结构性改动是入参：券的来源从"UserContext 隐式查我的券"变成
 * {@code userCouponIds + rules}（见 {@link IDiscountService} 的类注释），
 * 券的"资格"仍由数据库决定，规则串只做参数兜底。</p>
 *
 * <p><b>为什么用显式构造函数而不是 {@code @RequiredArgsConstructor}</b>：容器里有两个
 * {@link Executor} Bean（发券、优惠计算），按类型注入会歧义，必须在参数上写
 * {@code @Qualifier("discountSolutionExecutor")}；显式写构造函数最直观，不依赖 Lombok 的注解拷贝行为。</p>
 */
@Slf4j
@Service
public class DiscountServiceImpl implements IDiscountService {

    private final UserCouponMapper userCouponMapper;

    private final ICouponScopeService scopeService;

    private final Executor discountSolutionExecutor;

    /**
     * 初始化优惠所需的依赖与配置。
     *
     * @param userCouponMapper 用于访问用户优惠券mapper的依赖
     * @param scopeService 用于访问优惠券scopeservice的依赖
     * @param discountSolutionExecutor 传入的优惠solution执行器
     */
    public DiscountServiceImpl(UserCouponMapper userCouponMapper,
                               ICouponScopeService scopeService,
                               @Qualifier("discountSolutionExecutor") Executor discountSolutionExecutor) {
        this.userCouponMapper = userCouponMapper;
        this.scopeService = scopeService;
        this.discountSolutionExecutor = discountSolutionExecutor;
    }

    @Override
    public List<CouponDiscountDTO> findDiscountSolution(List<Long> userCouponIds, List<String> rules,
                                                       List<OrderCourseDTO> courses) {
        // 0.没有课程就算不出"按课程的优惠明细"，直接返回空方案（调用方按"无可用券"处理）
        if (CollUtils.isEmpty(courses)) {
            log.warn("优惠方案计算缺少课程列表，userCouponIds={}", userCouponIds);
            return CollUtils.emptyList();
        }
        // 1.查询我的所有可用优惠券（库为准，规则串兜底参数）
        List<DiscountRuleDTO> coupons = queryRules(userCouponIds, rules);
        if (CollUtils.isEmpty(coupons)) {
            return CollUtils.emptyList();
        }
        // 2.初筛：订单总价是否满足券的使用门槛
        int totalAmount = totalAmount(courses);
        List<DiscountRuleDTO> availableCoupons = coupons.stream()
                .filter(c -> canUse(totalAmount, c))
                .collect(Collectors.toList());
        if (CollUtils.isEmpty(availableCoupons)) {
            return CollUtils.emptyList();
        }
        // 3.细筛：找出每一张券的可用课程（限定了范围时按三级分类过滤），并校验课程总价
        Map<DiscountRuleDTO, List<OrderCourseDTO>> availableCouponMap = findAvailableCoupon(availableCoupons, courses);
        if (CollUtils.isEmpty(availableCouponMap)) {
            return CollUtils.emptyList();
        }
        // 4.排列组合出所有方案
        availableCoupons = new ArrayList<>(availableCouponMap.keySet());
        List<List<DiscountRuleDTO>> solutions = PermuteUtil.permute(availableCoupons);
        // 4.1.单独用一张券也是一个方案（全排列里不含"取子集"的情况）
        for (DiscountRuleDTO c : availableCoupons) {
            solutions.add(List.of(c));
        }
        // 5.并行计算每个方案的优惠明细
        List<CouponDiscountDTO> list = Collections.synchronizedList(new ArrayList<>(solutions.size()));
        CountDownLatch latch = new CountDownLatch(solutions.size());
        for (List<DiscountRuleDTO> solution : solutions) {
            CompletableFuture
                    .supplyAsync(() -> calculateSolutionDiscount(availableCouponMap, courses, solution),
                            discountSolutionExecutor)
                    // 用 whenComplete 而不是老项目的 thenAccept：单个方案抛异常时也要 countDown，
                    // 否则闭锁永远等不到 0，白白耗满 1 秒超时
                    .whenComplete((dto, e) -> {
                        if (e != null) {
                            log.error("优惠方案计算失败：{}", e.getMessage(), e);
                        } else if (dto != null) {
                            list.add(dto);
                        }
                        latch.countDown();
                    });
        }
        // 5.1.等待运算结束（与老项目一致：最多等 1 秒，算不完就用手上已有的结果）
        try {
            latch.await(1, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("优惠方案计算被中断，{}", e.getMessage());
        }
        // 6.筛选最优解
        return findBestSolution(list);
    }

    @Override
    public CouponDiscountDTO queryDiscountDetailByOrder(List<Long> userCouponIds, List<String> rules,
                                                       List<OrderCourseDTO> courses) {
        if (CollUtils.isEmpty(courses)) {
            log.warn("订单优惠明细计算缺少课程列表，userCouponIds={}", userCouponIds);
            return null;
        }
        // 1.查询用户优惠券（只认"未使用"的券，已用/已过期的不会被算进来）
        List<DiscountRuleDTO> coupons = queryRules(userCouponIds, rules);
        if (CollUtils.isEmpty(coupons)) {
            return null;
        }
        // 2.查询优惠券对应课程
        Map<DiscountRuleDTO, List<OrderCourseDTO>> availableCouponMap = findAvailableCoupon(coupons, courses);
        if (CollUtils.isEmpty(availableCouponMap)) {
            return null;
        }
        // 3.计算优惠明细（调用方指定的券"全都要用上"，不做排列组合）
        return calculateSolutionDiscount(availableCouponMap, courses, coupons);
    }

    /* ==================== 券的来源：数据库为准 + 规则串兜底 ==================== */

    /**
     * 查出本次参与计算的券。
     *
     * <p>三步：
     * <ol>
     *   <li>数据库：显式给了 {@code userCouponIds} 就按 id 查（只认未使用），
     *       没给就用 {@code UserContext} 查"当前用户的全部未使用券"（老 {@code findDiscountSolution} 的行为，
     *       结算页就是这种场景）——<b>这一步决定"哪些券有资格参与"</b>；</li>
     *   <li>规则串：全部解析一遍，解析不了的按条数打 WARN（契约不一致的早期信号）；</li>
     *   <li>合并：某张券在库里取不到折扣类型时（异常数据），按位置用规则串里的参数兜底。</li>
     * </ol>
     * 注意：<b>不会</b>把"库里查不到的券"凭规则串补进来 —— 那等于绕过 user_coupon 状态校验，
     * 已使用的券会被重复抵扣。</p>
     */
    private List<DiscountRuleDTO> queryRules(List<Long> userCouponIds, List<String> rules) {
        // 1.数据库
        List<Coupon> coupons;
        if (CollUtils.isEmpty(userCouponIds)) {
            Long userId = UserContext.getUser();
            if (userId == null) {
                log.warn("既没有传用户券id，也没有登录用户信息，无法计算优惠");
                return CollUtils.emptyList();
            }
            coupons = userCouponMapper.queryMyCoupons(userId);
        } else {
            coupons = userCouponMapper.queryCouponByUserCouponIds(userCouponIds, UserCouponStatus.UNUSED);
        }
        // 2.规则串（老 Discount#getRule 的输出）
        List<DiscountRuleDTO> parsed = DiscountRuleCodec.parseRules(rules);
        if (CollUtils.isNotEmpty(rules) && parsed.size() != rules.size()) {
            log.warn("优惠券规则串有 {} 条无法解析（共 {} 条）：{}",
                    rules.size() - parsed.size(), rules.size(), rules);
        }
        // 3.合并
        if (CollUtils.isEmpty(coupons)) {
            log.warn("未查询到可用于计算的用户券，userCouponIds={}", userCouponIds);
            return CollUtils.emptyList();
        }
        List<DiscountRuleDTO> result = new ArrayList<>(coupons.size());
        // 规则串与库里的券"按位对应"才敢用来兜底：条数不一致说明调用方给的规则串不是这一批券的，
        // 按位置硬套只会串味，此时宁可不兜底（折扣参数以库为准本来就是正常路径）
        boolean aligned = parsed.size() == coupons.size();
        for (int i = 0; i < coupons.size(); i++) {
            DiscountRuleDTO rule = DiscountRuleDTO.from(coupons.get(i));
            if (rule.getDiscountType() == null && aligned) {
                // 库里的折扣类型是空的（异常数据）：用同一位置的规则串补齐，至少不至于整单算不出优惠
                DiscountRuleDTO fallback = parsed.get(i);
                rule.setDiscountType(fallback.getDiscountType())
                        .setThresholdAmount(fallback.getThresholdAmount())
                        .setDiscountValue(fallback.getDiscountValue())
                        .setMaxDiscountAmount(fallback.getMaxDiscountAmount());
            }
            result.add(rule);
        }
        return result;
    }

    private boolean canUse(int totalAmount, DiscountRuleDTO rule) {
        Discount discount = DiscountStrategy.getDiscount(rule.getDiscountType());
        return discount != null && discount.canUse(totalAmount, rule);
    }

    /* ==================== 方案计算 ==================== */

    /** 找出每张券实际可用的课程；限定了范围的券按 coupon_scope 里的三级分类过滤 */
    private Map<DiscountRuleDTO, List<OrderCourseDTO>> findAvailableCoupon(List<DiscountRuleDTO> rules,
                                                                          List<OrderCourseDTO> courses) {
        Map<DiscountRuleDTO, List<OrderCourseDTO>> map = new HashMap<>(rules.size());
        for (DiscountRuleDTO rule : rules) {
            List<OrderCourseDTO> availableCourses = courses;
            if (Boolean.TRUE.equals(rule.getSpecific()) && rule.getCouponId() != null) {
                // 1.限定了范围，查询券的可用范围（三级分类id）
                List<CouponScope> scopes = scopeService.lambdaQuery()
                        .eq(CouponScope::getCouponId, rule.getCouponId()).list();
                Set<Long> scopeIds = scopes.stream().map(CouponScope::getBizId).collect(Collectors.toSet());
                // 2.筛选课程
                availableCourses = courses.stream()
                        .filter(c -> c.getCateId() != null && scopeIds.contains(c.getCateId()))
                        .collect(Collectors.toList());
            }
            if (CollUtils.isEmpty(availableCourses)) {
                // 没有任何可用课程，抛弃
                continue;
            }
            // 3.判断课程总价是否达到券的使用门槛
            if (canUse(totalAmount(availableCourses), rule)) {
                map.put(rule, availableCourses);
            }
        }
        return map;
    }

    /** 计算一个用券组合的优惠明细 */
    private CouponDiscountDTO calculateSolutionDiscount(Map<DiscountRuleDTO, List<OrderCourseDTO>> couponMap,
                                                        List<OrderCourseDTO> courses,
                                                        List<DiscountRuleDTO> solution) {
        // 1.初始化DTO
        CouponDiscountDTO dto = new CouponDiscountDTO();
        // 2.初始化折扣明细的映射（key=课程id，value=已优惠金额）
        Map<Long, Integer> detailMap = courses.stream()
                .collect(Collectors.toMap(OrderCourseDTO::getId, oc -> 0, (a, b) -> b));
        dto.setDiscountDetail(detailMap);
        // 3.计算折扣
        for (DiscountRuleDTO rule : solution) {
            // 3.1.获取优惠券限定范围对应的课程
            List<OrderCourseDTO> availableCourses = couponMap.get(rule);
            if (CollUtils.isEmpty(availableCourses)) {
                // 该券在该方案里不可用（细筛阶段被剔除），跳过
                continue;
            }
            // 3.2.计算课程总价(课程原价 - 折扣明细)
            int totalAmount = availableCourses.stream()
                    .mapToInt(oc -> price(oc) - detailMap.getOrDefault(oc.getId(), 0)).sum();
            // 3.3.判断是否可用
            Discount discount = DiscountStrategy.getDiscount(rule.getDiscountType());
            if (discount == null || !discount.canUse(totalAmount, rule)) {
                // 券不可用，跳过
                continue;
            }
            // 3.4.计算优惠金额
            int discountAmount = discount.calculateDiscount(totalAmount, rule);
            // 3.5.计算优惠明细
            calculateDiscountDetails(detailMap, availableCourses, totalAmount, discountAmount);
            // 3.6.更新DTO数据（ids 是"用户券id"，也就是 user_coupon.id）
            if (rule.getUserCouponId() != null) {
                dto.getIds().add(rule.getUserCouponId());
            }
            dto.getRules().add(discount.getRule(rule));
            dto.setDiscountAmount(discountAmount + dto.getDiscountAmount());
        }
        return dto;
    }

    /** 把一张券的优惠金额按课程价格占比摊到各课程上，最后一段用"总额 - 已分配"兜底，保证不丢分 */
    private void calculateDiscountDetails(Map<Long, Integer> detailMap, List<OrderCourseDTO> courses,
                                          int totalAmount, int discountAmount) {
        int times = 0;
        int remainDiscount = discountAmount;
        for (OrderCourseDTO course : courses) {
            // 更新课程已计算数量
            times++;
            int discount;
            // 判断是否是最后一个课程
            if (times == courses.size()) {
                // 是最后一个课程，总折扣金额 - 之前所有商品的折扣金额之和
                discount = remainDiscount;
            } else {
                // 计算折扣明细（课程价格在总价中占的比例，乘以总的折扣）
                discount = totalAmount == 0 ? 0 : discountAmount * price(course) / totalAmount;
                remainDiscount -= discount;
            }
            // 更新折扣明细
            detailMap.put(course.getId(), discount + detailMap.getOrDefault(course.getId(), 0));
        }
    }

    /**
     * 筛选最优解：先用券组合相同时优惠金额最大者，再用优惠金额相同时用券数量最少者，最后取交集。
     * <p>与老项目完全一致，只把 {@code CollUtils.intersection}（新项目没有这个方法）换成
     * {@link Set#retainAll} 实现同样的交集语义。</p>
     */
    private List<CouponDiscountDTO> findBestSolution(List<CouponDiscountDTO> list) {
        // 1.准备Map记录最优解
        Map<String, CouponDiscountDTO> moreDiscountMap = new HashMap<>();
        Map<Integer, CouponDiscountDTO> lessCouponMap = new HashMap<>();
        // 2.遍历，筛选最优解
        for (CouponDiscountDTO solution : list) {
            // 2.1.计算当前方案的id组合
            String ids = solution.getIds().stream()
                    .sorted(Long::compare).map(String::valueOf).collect(Collectors.joining(","));
            // 2.2.比较用券相同时，优惠金额是否最大
            CouponDiscountDTO best = moreDiscountMap.get(ids);
            if (best != null && best.getDiscountAmount() >= solution.getDiscountAmount()) {
                // 当前方案优惠金额少，跳过
                continue;
            }
            // 2.3.比较金额相同时，用券数量是否最少
            best = lessCouponMap.get(solution.getDiscountAmount());
            int size = solution.getIds().size();
            if (size > 1 && best != null && best.getIds().size() <= size) {
                // 当前方案用券更多，放弃
                continue;
            }
            // 2.4.更新最优解
            moreDiscountMap.put(ids, solution);
            lessCouponMap.put(solution.getDiscountAmount(), solution);
        }
        // 3.求交集
        Collection<CouponDiscountDTO> moreDiscounts = moreDiscountMap.values();
        Set<CouponDiscountDTO> bestSolutions = new LinkedHashSet<>(moreDiscounts);
        bestSolutions.retainAll(new HashSet<>(lessCouponMap.values()));
        // 4.排序，按优惠金额降序
        return bestSolutions.stream()
                .sorted(Comparator.comparingInt(CouponDiscountDTO::getDiscountAmount).reversed())
                .collect(Collectors.toList());
    }

    /* ==================== 小工具 ==================== */

    private int totalAmount(List<OrderCourseDTO> courses) {
        return courses.stream().mapToInt(this::price).sum();
    }

    /** nullable 价格兜底：proto/sql 都可能给 null，直接拆箱会 NPE */
    private int price(OrderCourseDTO course) {
        return course.getPrice() == null ? 0 : course.getPrice();
    }
}
