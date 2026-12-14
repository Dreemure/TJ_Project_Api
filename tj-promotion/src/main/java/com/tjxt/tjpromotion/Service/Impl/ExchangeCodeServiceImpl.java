package com.tjxt.tjpromotion.Service.Impl;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjpromotion.Constants.PromotionConstants;
import com.tjxt.tjpromotion.Entity.Coupon;
import com.tjxt.tjpromotion.Entity.ExchangeCode;
import com.tjxt.tjpromotion.Mapper.ExchangeCodeMapper;
import com.tjxt.tjpromotion.Model.Query.CodeQuery;
import com.tjxt.tjpromotion.Model.Vo.ExchangeCodeVO;
import com.tjxt.tjpromotion.Service.IExchangeCodeService;
import com.tjxt.tjpromotion.Utils.CodeUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.BoundValueOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * <p>
 * 兑换码 服务实现类
 * </p>
 * <p>兑换码 id 就是 Redis 自增出来的序列号，因此主键策略是 {@code IdType.INPUT}（见 {@link ExchangeCode}）。</p>
 * <p>显式写构造函数（而不是 {@code @RequiredArgsConstructor}）：{@code serialOps} 需要在构造时就从
 * {@link StringRedisTemplate} 派生出来，字段初始化表达式写不了这个依赖。</p>
 */
@Slf4j
@Service
public class ExchangeCodeServiceImpl extends ServiceImpl<ExchangeCodeMapper, ExchangeCode> implements IExchangeCodeService {

    private final StringRedisTemplate redisTemplate;

    private final BoundValueOperations<String, String> serialOps;

    /**
     * 初始化兑换编码所需的依赖与配置。
     *
     * @param redisTemplate 用于访问stringRedis的依赖
     */
    public ExchangeCodeServiceImpl(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
        this.serialOps = redisTemplate.boundValueOps(PromotionConstants.COUPON_CODE_SERIAL_KEY);
    }

    @Override
    @Async("generateExchangeCodeExecutor")
    public void asyncGenerateCode(Coupon coupon) {
        // 发放数量
        Integer totalNum = coupon.getTotalNum();
        if (totalNum == null || totalNum <= 0) {
            log.warn("优惠券总量非法，跳过兑换码生成：couponId={}, totalNum={}", coupon.getId(), totalNum);
            return;
        }
        // 1.获取Redis自增序列号
        Long result = serialOps.increment(totalNum);
        if (result == null) {
            return;
        }
        int maxSerialNum = result.intValue();
        List<ExchangeCode> list = new ArrayList<>(totalNum);
        for (int serialNum = maxSerialNum - totalNum + 1; serialNum <= maxSerialNum; serialNum++) {
            // 2.生成兑换码
            String code = CodeUtil.generateCode(serialNum, coupon.getId());
            ExchangeCode e = new ExchangeCode();
            e.setId(serialNum);
            e.setCode(code);
            e.setExchangeTargetId(coupon.getId());
            e.setExpiredTime(coupon.getIssueEndTime());
            list.add(e);
        }
        // 3.保存数据库
        saveBatch(list);

        // 4.写入Redis缓存，member：couponId，score：兑换码的最大序列号
        redisTemplate.opsForZSet().add(PromotionConstants.COUPON_RANGE_KEY, coupon.getId().toString(), maxSerialNum);
        log.info("兑换码生成完成：couponId={}, 数量={}, 最大序列号={}", coupon.getId(), totalNum, maxSerialNum);
    }

    @Override
    public boolean updateExchangeMark(long serialNum, boolean mark) {
        Boolean boo = redisTemplate.opsForValue().setBit(PromotionConstants.COUPON_CODE_MAP_KEY, serialNum, mark);
        return boo != null && boo;
    }

    @Override
    public PageDTO<ExchangeCodeVO> queryCodePage(CodeQuery query) {
        // 1.分页查询兑换码
        Page<ExchangeCode> page = lambdaQuery()
                .eq(ExchangeCode::getStatus, query.getStatus())
                .eq(ExchangeCode::getExchangeTargetId, query.getCouponId())
                .page(query.toMpPage());
        // 2.返回数据
        return PageDTO.of(page, c -> new ExchangeCodeVO(c.getId(), c.getCode()));
    }

    private static final int MAX_EXPORT_ROWS = 100_000;

    @Override
    public List<ExchangeCode> listCodesForExport(Long couponId, Integer status) {
        return lambdaQuery()
                .eq(ExchangeCode::getExchangeTargetId, couponId)
                .eq(status != null, ExchangeCode::getStatus, status)
                .orderByAsc(ExchangeCode::getId)
                .last("LIMIT " + MAX_EXPORT_ROWS)
                .list();
    }

    @Override
    public Long exchangeTargetId(long serialNum) {
        // 1.查询score值比当前序列号大的第一个优惠券
        Set<String> results = redisTemplate.opsForZSet().rangeByScore(
                PromotionConstants.COUPON_RANGE_KEY, serialNum, serialNum + 5000, 0L, 1L);
        if (CollUtils.isEmpty(results)) {
            return null;
        }
        // 2.数据转换
        String next = results.iterator().next();
        return Long.parseLong(next);
    }
}
