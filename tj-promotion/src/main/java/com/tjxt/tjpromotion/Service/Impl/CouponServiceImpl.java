package com.tjxt.tjpromotion.Service.Impl;

import com.alibaba.fastjson2.TypeReference;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.BizIllegalException;
import com.tjxt.tjcommon.Cache.RedisCacheHelper;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.DateUtils;
import com.tjxt.tjcommon.Utils.NumberUtils;
import com.tjxt.tjcommon.Utils.StringUtils;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Cache.CategoryCache;
import com.tjxt.tjpromotion.Constants.PromotionConstants;
import com.tjxt.tjpromotion.Constants.PromotionErrorInfo;
import com.tjxt.tjpromotion.Entity.Coupon;
import com.tjxt.tjpromotion.Entity.CouponScope;
import com.tjxt.tjpromotion.Entity.UserCoupon;
import com.tjxt.tjpromotion.Enums.CouponStatus;
import com.tjxt.tjpromotion.Enums.ObtainType;
import com.tjxt.tjpromotion.Enums.UserCouponStatus;
import com.tjxt.tjpromotion.Mapper.CouponMapper;
import com.tjxt.tjpromotion.Model.Dto.CouponFormDTO;
import com.tjxt.tjpromotion.Model.Dto.CouponIssueFormDTO;
import com.tjxt.tjpromotion.Model.Query.CouponQuery;
import com.tjxt.tjpromotion.Model.Vo.CouponDetailVO;
import com.tjxt.tjpromotion.Model.Vo.CouponPageVO;
import com.tjxt.tjpromotion.Model.Vo.CouponScopeVO;
import com.tjxt.tjpromotion.Model.Vo.CouponVO;
import com.tjxt.tjpromotion.Service.ICouponScopeService;
import com.tjxt.tjpromotion.Service.ICouponService;
import com.tjxt.tjpromotion.Service.IExchangeCodeService;
import com.tjxt.tjpromotion.Service.IUserCouponService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * <p>
 * 优惠券的规则信息 服务实现类
 * </p>
 *
 * <p><b>发放的两条路</b>：
 * <ol>
 *   <li>立刻发放（{@link #beginIssue}）：状态置"发放中" + 券的库存/时间写进 Redis Hash
 *       （领券 Lua 脚本读的就是这几个字段），若券是"兑换码"类型还要生成兑换码；</li>
 *   <li>预约发放：状态置"未开始"，等到发放时间由 PowerJob 任务（{@link #beginIssueByTask}）
 *       批量改成"发放中"并补缓存。</li>
 * </ol></p>
 *
 * <p><b>批量写缓存的写法</b>：老项目用 {@code redisTemplate.executePipelined + StringRedisConnection.hMSet}
 * 做管道批处理，新项目这层 Redis 连接 API 已标记为过时，且单批最多 20 条券，收益极小，
 * 这里改成等价的 {@code opsForHash().putAll} 循环（语义一致，去掉一处过时 API 风险）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CouponServiceImpl extends ServiceImpl<CouponMapper, Coupon> implements ICouponService {

    private static final Duration ISSUING_COUPON_TTL = Duration.ofMinutes(2);

    /** 定时发券任务的默认批大小（PowerJob 未传参时使用） */
    private static final int DEFAULT_ISSUE_BATCH_SIZE = 20;

    /**
     * "不限制"哨兵值：券缓存 Hash 里 {@code totalNum}/{@code userLimit} 为它时表示
     * "总量不限"/"不限领"（对应 {@code coupon.total_num}/{@code user_limit} 为 NULL 的语义，
     * 与 {@link #canReceive} 的判空口径一致）。
     * <p>两个 Lua 脚本（{@code lua/receive_coupon.lua}、{@code lua/exchange_coupon.lua}）
     * 按同一数值判断，改这里必须同步改脚本。</p>
     */
    private static final int NO_LIMIT = -1;

    private final ICouponScopeService scopeService;

    private final IExchangeCodeService codeService;

    private final IUserCouponService userCouponService;

    /** 分类缓存（SDK 自动装配：Caffeine + gRPC 调课程服务），用于把三级分类id翻译成分类名 */
    private final CategoryCache categoryCache;

    private final StringRedisTemplate redisTemplate;

    private final RedisCacheHelper cacheHelper;

    @Override
    @Transactional
    public void saveCoupon(CouponFormDTO dto) {
        // 1.保存优惠券
        Coupon coupon = BeanUtils.copyBean(dto, Coupon.class);
        // 1.1.状态固定为"待发放"，发放数量/使用数量归零（老项目靠数据库默认值，这里显式给，避免 null）
        coupon.setStatus(CouponStatus.DRAFT);
        coupon.setIssueNum(0);
        coupon.setUsedNum(0);
        coupon.setType(1);
        save(coupon);

        if (!Boolean.TRUE.equals(dto.getSpecific())) {
            // 没有范围限定
            return;
        }
        // 2.保存限定范围（三级分类id）
        List<Long> scopes = dto.getScopes();
        if (CollUtils.isEmpty(scopes)) {
            throw new BadRequestException(PromotionErrorInfo.Msg.COUPON_SCOPE_EMPTY);
        }
        Long couponId = coupon.getId();
        List<CouponScope> list = scopes.stream()
                .map(bizId -> new CouponScope().setBizId(bizId).setCouponId(couponId))
                .collect(Collectors.toList());
        scopeService.saveBatch(list);
    }

    @Override
    public PageDTO<CouponPageVO> queryCouponByPage(CouponQuery query) {
        Integer status = query.getStatus();
        String name = query.getName();
        Integer type = query.getType();
        // 1.分页查询（默认按创建时间倒序）
        Page<Coupon> page = lambdaQuery()
                .eq(type != null, Coupon::getDiscountType, type)
                .eq(status != null, Coupon::getStatus, status)
                .like(StringUtils.isNotBlank(name), Coupon::getName, name)
                .page(query.toMpPageDefaultSortByCreateTimeDesc());
        // 2.处理VO
        List<Coupon> records = page.getRecords();
        if (CollUtils.isEmpty(records)) {
            return PageDTO.empty(page);
        }
        List<CouponPageVO> list = BeanUtils.copyList(records, CouponPageVO.class);
        // 3.返回
        return PageDTO.of(page, list);
    }

    @Override
    @Transactional
    public void beginIssue(CouponIssueFormDTO dto) {
        // 1.查询优惠券
        Coupon coupon = getById(dto.getId());
        if (coupon == null) {
            throw new BadRequestException(PromotionErrorInfo.Msg.COUPON_NOT_EXISTS);
        }
        // 2.判断优惠券状态，是否是暂停或待发放
        if (coupon.getStatus() != CouponStatus.DRAFT && coupon.getStatus() != CouponStatus.PAUSE) {
            throw new BizIllegalException(PromotionErrorInfo.Msg.COUPON_STATUS_ERROR);
        }
        // 3.判断是否是立刻发放
        LocalDateTime issueBeginTime = dto.getIssueBeginTime();
        LocalDateTime now = LocalDateTime.now();
        boolean isBegin = issueBeginTime == null || !issueBeginTime.isAfter(now);
        // 4.更新优惠券
        Coupon c = BeanUtils.copyBean(dto, Coupon.class);
        if (isBegin) {
            c.setStatus(CouponStatus.ISSUING);
            c.setIssueBeginTime(now);
        } else {
            c.setStatus(CouponStatus.UN_ISSUE);
        }
        updateById(c);

        // 5.立刻发放的要写缓存（领券 Lua 脚本读它做库存/时间校验）
        if (isBegin) {
            coupon.setIssueBeginTime(c.getIssueBeginTime());
            coupon.setIssueEndTime(c.getIssueEndTime());
            cacheCouponInfo(coupon);
        }

        // 6.判断是否需要生成兑换码：获取方式是"指定发放"且原本是"待发放"
        if (coupon.getObtainWay() == ObtainType.ISSUE && coupon.getStatus() == CouponStatus.DRAFT) {
            coupon.setIssueEndTime(c.getIssueEndTime());
            codeService.asyncGenerateCode(coupon);
        }
        cacheHelper.evictAfterCommit(PromotionConstants.ISSUING_COUPON_LIST_KEY);
    }

    /** 把券的"发放截止时间 + 库存 + 限领"写进 Redis Hash（领券 Lua 脚本的 KEYS[1]） */
    private void cacheCouponInfo(Coupon coupon) {
        redisTemplate.opsForHash().putAll(
                PromotionConstants.COUPON_CACHE_KEY_PREFIX + coupon.getId(), couponCacheMap(coupon));
    }

    /**
     * 券的缓存字段。
     * <p><b>时间单位约定</b>：两个时间都写入【毫秒】时间戳，Lua 脚本（{@code lua/*.lua}）里
     * 同样把 {@code redis.call('time')} 的 [秒, 微秒] 换算成毫秒后比较 —— 两边单位必须一致，
     * 改这里就要同步改那两个脚本。</p>
     *
     * <p><b>为什么四个字段都要兜底（相对老项目的有意增强）</b>：{@code db/schema.sql} 的
     * {@code coupon} 表里 {@code issue_begin_time / issue_end_time / total_num / user_limit}
     * 全部是 {@code DEFAULT NULL}（第 2762~2771 行），而老项目直接取值，会写出两种"坏值"：
     * <ul>
     *   <li>{@code String.valueOf((Object) null)} → 字符串 {@code "null"}，
     *       脚本里 {@code tonumber("null")} 得 nil，再拿 nil 做比较/算术 → 脚本直接报错，领券接口 500；</li>
     *   <li>{@code DateUtils.toEpochMilli(null)}：hutool 的实现是
     *       {@code toInstant(null).toEpochMilli()}，对 null 会 NPE，连脚本都执行不到。</li>
     * </ul>
     * 因此这里统一改写"哨兵值"，并同步改了两个 Lua 脚本按同一口径解析：
     * <ul>
     *   <li>{@code issueEndTime = 0} → 不限制结束时间（脚本跳过"活动已结束"判断）；</li>
     *   <li>{@code totalNum = -1}（{@link #NO_LIMIT}）→ 总量不限（跳过库存判断，也不做扣减）；</li>
     *   <li>{@code userLimit = -1}（{@link #NO_LIMIT}）→ 不限领（用户领券次数照旧累加，只跳过次数判断）；</li>
     *   <li>{@code issueBeginTime = 0} → 脚本本来就不读该字段，写 0 只是为了避免 NPE。</li>
     * </ul>
     * <b>正常路径行为不变</b>：四个字段都有值时，写出的字符串与改动前逐字相同
     * （{@code String.valueOf(long)} 与 {@code String.valueOf(Integer)} 对非 null 值的十进制表示一致）。</p>
     */
    private Map<String, String> couponCacheMap(Coupon coupon) {
        Map<String, String> map = new HashMap<>(4);
        map.put("issueBeginTime", String.valueOf(epochMilliOrZero(coupon.getIssueBeginTime())));
        map.put("issueEndTime", String.valueOf(epochMilliOrZero(coupon.getIssueEndTime())));
        // totalNum / userLimit 为 null 时写 -1（"不限"哨兵），避免把字符串 "null" 写进 Redis
        map.put("totalNum", String.valueOf(coupon.getTotalNum() == null ? NO_LIMIT : coupon.getTotalNum()));
        map.put("userLimit", String.valueOf(coupon.getUserLimit() == null ? NO_LIMIT : coupon.getUserLimit()));
        return map;
    }

    /**
     * 时间 → 毫秒时间戳；null 返回 0（0 在 Lua 里表示"不限制"）。
     * <p>hutool 的 {@code DateUtils.toEpochMilli(null)} 会 NPE，所以必须先判空再转换。</p>
     */
    private static long epochMilliOrZero(LocalDateTime time) {
        return time == null ? 0L : DateUtils.toEpochMilli(time);
    }

    @Override
    public List<CouponVO> queryIssuingCoupons() {
        List<Coupon> coupons = cacheHelper.getOrLoad(
                PromotionConstants.ISSUING_COUPON_LIST_KEY,
                new TypeReference<List<Coupon>>() {
                },
                ISSUING_COUPON_TTL,
                Duration.ofSeconds(15),
                this::loadIssuingCoupons);
        if (CollUtils.isEmpty(coupons)) {
            return CollUtils.emptyList();
        }
        return buildIssuingCouponVos(coupons);
    }

    private List<Coupon> loadIssuingCoupons() {
        // 1.查询发放中的优惠券列表（只查手动领取的）
        return lambdaQuery()
                .eq(Coupon::getStatus, CouponStatus.ISSUING)
                .eq(Coupon::getObtainWay, ObtainType.PUBLIC)
                .list();
    }

    private List<CouponVO> buildIssuingCouponVos(List<Coupon> coupons) {
        if (CollUtils.isEmpty(coupons)) {
            return CollUtils.emptyList();
        }
        // 2.统计当前用户已经领取的优惠券的信息
        List<Long> couponIds = coupons.stream().map(Coupon::getId).collect(Collectors.toList());
        List<UserCoupon> userCoupons = userCouponService.lambdaQuery()
                .eq(UserCoupon::getUserId, UserContext.getUser())
                .in(UserCoupon::getCouponId, couponIds)
                .list();
        // 2.1.已领取数量（用来判断是否超过每人限领）
        Map<Long, Long> issuedMap = userCoupons.stream()
                .collect(Collectors.groupingBy(UserCoupon::getCouponId, Collectors.counting()));
        // 2.2.已领取且未使用的数量（用来判断是否"可以使用"）
        Map<Long, Long> unusedMap = userCoupons.stream()
                .filter(uc -> uc.getStatus() == UserCouponStatus.UNUSED)
                .collect(Collectors.groupingBy(UserCoupon::getCouponId, Collectors.counting()));
        // 3.封装VO结果
        List<CouponVO> list = new ArrayList<>(coupons.size());
        for (Coupon c : coupons) {
            CouponVO vo = BeanUtils.copyBean(c, CouponVO.class);
            list.add(vo);
            // 3.1.是否可以领取
            vo.setAvailable(canReceive(c, issuedMap.getOrDefault(c.getId(), 0L)));
            // 3.2.是否可以使用：当前用户已经领取并且未使用的优惠券数量 > 0
            vo.setReceived(unusedMap.getOrDefault(c.getId(), 0L) > 0);
        }
        return list;
    }

    /**
     * 当前用户能否再领这张券：库存没发完 且 该用户领取数没到每人限领。
     *
     * <p><b>为什么要判空</b>：{@code db/schema.sql} 的 {@code coupon} 表里
     * {@code total_num / issue_num / user_limit} 都是 {@code int DEFAULT NULL}
     * （第 2768~2771 行），直接拆箱比较会 500。按表注释的语义处理：
     * <ul>
     *   <li>{@code total_num} 为 null → 视为<b>总量不限</b>（老项目"0 代表无上限"的同义处理）；</li>
     *   <li>{@code issue_num} 为 null → 视为 0，即"还没发出去过"；</li>
     *   <li>{@code user_limit} 为 null → 视为<b>不限领</b>。</li>
     * </ul>
     * </p>
     */
    private boolean canReceive(Coupon coupon, long issuedNum) {
        int issueNum = NumberUtils.null2Zero(coupon.getIssueNum());
        if (coupon.getTotalNum() != null && issueNum >= coupon.getTotalNum()) {
            // 库存已发完
            return false;
        }
        return coupon.getUserLimit() == null || issuedNum < coupon.getUserLimit();
    }

    @Override
    @Transactional
    public void pauseIssue(Long id) {
        // 1.查询旧优惠券
        Coupon coupon = getById(id);
        if (coupon == null) {
            throw new BadRequestException(PromotionErrorInfo.Msg.COUPON_NOT_EXISTS);
        }

        // 2.当前券状态必须是未开始或进行中
        CouponStatus status = coupon.getStatus();
        if (status != CouponStatus.UN_ISSUE && status != CouponStatus.ISSUING) {
            // 状态错误，直接结束
            return;
        }

        // 3.更新状态（带状态条件，保证并发下只有一次生效）
        boolean success = lambdaUpdate()
                .set(Coupon::getStatus, CouponStatus.PAUSE)
                .eq(Coupon::getId, id)
                .in(Coupon::getStatus, CouponStatus.UN_ISSUE, CouponStatus.ISSUING)
                .update();
        if (!success) {
            // 可能是重复更新，结束
            log.error(PromotionErrorInfo.Msg.COUPON_PAUSE_REPEAT);
        }

        // 4.删除缓存（领券脚本查不到 key 会直接拒绝领券）
        redisTemplate.delete(PromotionConstants.COUPON_CACHE_KEY_PREFIX + id);
        cacheHelper.evictAfterCommit(PromotionConstants.ISSUING_COUPON_LIST_KEY);
    }

    @Override
    public void deleteById(Long id) {
        // 1.查询
        Coupon coupon = getById(id);
        if (coupon == null || coupon.getStatus() != CouponStatus.DRAFT) {
            throw new BadRequestException(PromotionErrorInfo.Msg.COUPON_NOT_EXISTS_OR_IN_USE);
        }
        // 2.删除优惠券（带状态条件，避免并发下删掉已发放的券）
        boolean success = remove(new LambdaQueryWrapper<Coupon>()
                .eq(Coupon::getId, id)
                .eq(Coupon::getStatus, CouponStatus.DRAFT)
        );
        if (!success) {
            throw new BadRequestException(PromotionErrorInfo.Msg.COUPON_NOT_EXISTS_OR_IN_USE);
        }
        // 3.删除优惠券对应限定范围
        if (!Boolean.TRUE.equals(coupon.getSpecific())) {
            cacheHelper.evictAfterCommit(PromotionConstants.ISSUING_COUPON_LIST_KEY);
            return;
        }
        scopeService.remove(new LambdaQueryWrapper<CouponScope>().eq(CouponScope::getCouponId, id));
        cacheHelper.evictAfterCommit(PromotionConstants.ISSUING_COUPON_LIST_KEY);
    }

    @Override
    public CouponDetailVO queryCouponById(Long id) {
        // 1.查询优惠券
        Coupon coupon = getById(id);
        // 2.转换VO
        CouponDetailVO vo = BeanUtils.copyBean(coupon, CouponDetailVO.class);
        if (vo == null || !Boolean.TRUE.equals(coupon.getSpecific())) {
            // 数据不存在，或者没有限定范围，直接结束
            return vo;
        }
        // 3.查询限定范围
        List<CouponScope> scopes = scopeService.lambdaQuery().eq(CouponScope::getCouponId, id).list();
        if (CollUtils.isEmpty(scopes)) {
            return vo;
        }
        // 3.1.分类名来自 SDK 的 CategoryCache（gRPC 调课程服务 + 本地缓存）
        List<CouponScopeVO> scopeVOS = scopes.stream()
                .map(CouponScope::getBizId)
                .map(cateId -> new CouponScopeVO(cateId, categoryName(cateId)))
                .collect(Collectors.toList());
        vo.setScopes(scopeVOS);
        return vo;
    }

    @Override
    public void beginIssueBatch(List<Coupon> coupons) {
        // 1.更新券状态
        for (Coupon c : coupons) {
            c.setStatus(CouponStatus.ISSUING);
        }
        updateBatchById(coupons);
        // 2.批量写缓存
        for (Coupon coupon : coupons) {
            cacheCouponInfo(coupon);
        }
        cacheHelper.evictAfterCommit(PromotionConstants.ISSUING_COUPON_LIST_KEY);
    }

    @Override
    public int beginIssueByTask(int size) {
        int batchSize = size <= 0 ? DEFAULT_ISSUE_BATCH_SIZE : size;
        // 1.查询"未开始"且已到发放时间的券（预约发放的时间存在 issue_begin_time）
        //    注意：老项目这里条件写的是 term_begin_time（券的有效期开始），会让"设置了发放时间"的券
        //    一直发不出去，这里按业务本意改成 issue_begin_time。
        Page<Coupon> page = lambdaQuery()
                .eq(Coupon::getStatus, CouponStatus.UN_ISSUE)
                .le(Coupon::getIssueBeginTime, LocalDateTime.now())
                .page(new Page<>(1, batchSize));
        // 2.发放优惠券
        List<Coupon> records = page.getRecords();
        if (CollUtils.isEmpty(records)) {
            return 0;
        }
        beginIssueBatch(records);
        log.info("定时发放优惠券 {} 张", records.size());
        return records.size();
    }

    /**
     * 取三级分类的分类全名（一级/二级/三级）。
     * <p>SDK 的 {@code CategoryCache} 在"分类id不在缓存里"时会 NPE（{@code map.get(id).getParentId()}），
     * 而分类数据来自课程服务，属于外部依赖 —— 这里兜底成 null，不让优惠券详情接口整体失败。</p>
     */
    private String categoryName(Long cateId) {
        try {
            return categoryCache.getNameByLv3Id(cateId);
        } catch (Exception e) {
            log.warn("查询分类名称失败，cateId={}，原因：{}", cateId, e.getMessage());
            return null;
        }
    }
}
