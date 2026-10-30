package com.tjxt.tjpromotion.Utils;

import com.tjxt.tjpromotion.Enums.DiscountType;
import com.tjxt.tjpromotion.Model.Dto.DiscountRuleDTO;
import com.tjxt.tjpromotion.Strategy.Discount.Discount;
import com.tjxt.tjpromotion.Strategy.Discount.DiscountStrategy;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 优惠券"规则串"编解码器。
 *
 * <p><b>为什么需要它</b>：新契约 {@code PromotionService} 的 {@code FindDiscountSolution} /
 * {@code QueryDiscountDetailByOrder} 请求里带的是 {@code repeated string rules}
 * （老 {@code Discount#getRule} 生成的规则描述），而不是优惠券实体。服务端要把这份规则串
 * "翻译"回折扣参数（类型/门槛/折扣值/上限）才能算优惠，本类就是那层翻译。</p>
 *
 * <p><b>支持的两种写法</b>（解析时都认，{@link #render} 统一输出第 1 种，与老项目展示文案一致）：</p>
 * <ol>
 *   <li>老项目的展示文案（精确来源见 {@code Strategy/Discount/*} 的 RULE_TEMPLATE）：
 *     <ul>
 *       <li>{@code 满100.00减10.00} → 满减（4）：门槛100元、减10元</li>
 *       <li>{@code 每满100.00减10.00，上限30.00} → 每满减（1）</li>
 *       <li>{@code 满100.00打8.0折，上限50.00元} → 折扣（2），折扣率 80</li>
 *       <li>{@code 无门槛抵5.00元} → 无门槛（3）</li>
 *     </ul>
 *   </li>
 *   <li>结构化写法（无精度损失，推荐机器间传递）：
 *     <ul>
 *       <li>{@code 4:10000:1000:0} —— {@code 折扣类型:门槛:折扣值:上限}，单位分；</li>
 *       <li>{@code type=4,threshold=10000,value=1000,max=0} —— 同上，带字段名。</li>
 *     </ul>
 *   </li>
 * </ol>
 *
 * <p><b>为什么保留展示文案解析</b>：展示文案里的金额是"元 + 两位小数"，而老项目的
 * {@code NumberUtils.scaleToStr} 在小数部分不补前导零（10005 分会渲染成 {@code 100.5}），
 * 靠文案回推有丢精度的风险（上面例子会回到 10050）。所以：<b>展示文案仅作兜底</b>，
 * 服务端算折扣优先用数据库里的 {@code coupon} 记录（精确），规则串解析结果只在
 * "某张券的记录查不到"或"调用方只给了规则串"时参与计算。跨服务传递规则时建议用结构化写法。</p>
 */
public class DiscountRuleCodec {

    /** 结构化写法之一：{@code 类型:门槛:折扣值:上限} */
    private static final Pattern COLON_FORM = Pattern.compile("^(\\d+)\\s*:\\s*(\\d+)\\s*:\\s*(\\d+)\\s*:\\s*(\\d+)$");
    /** 结构化写法之二：{@code type=..,threshold=..,value=..,max=..} */
    private static final Pattern KV_FIELD = Pattern.compile("(type|threshold|value|max)\\s*=\\s*(\\d+)");
    /** 数字（整数或小数），用于从展示文案里取金额 */
    private static final String NUM = "(\\d+(?:\\.\\d+)?)";

    private static final Pattern PER_PRICE_FORM = Pattern.compile("^每满" + NUM + "减" + NUM);
    private static final Pattern RATE_FORM = Pattern.compile("^满" + NUM + "打" + NUM + "折");
    private static final Pattern PRICE_FORM = Pattern.compile("^满" + NUM + "减" + NUM);
    private static final Pattern NO_THRESHOLD_FORM = Pattern.compile("无门槛[^\\d]*" + NUM);
    /** 展示文案里的"上限X [元]" */
    private static final Pattern MAX_FORM = Pattern.compile("上限\\s*" + NUM);

    private DiscountRuleCodec() {
    }

    /* ==================== 渲染：规则 → 规则串 ==================== */

    /**
     * 把折扣规则渲染成老项目同款的展示文案（订单详情的"优惠明细"就是这么展示的）。
     *
     * @param rule 折扣规则
     * @return 规则描述；{@code rule} 为空或折扣类型未知时返回空串（不抛异常，避免影响下单主流程）
     */
    public static String render(DiscountRuleDTO rule) {
        if (rule == null) {
            return "";
        }
        Discount discount = DiscountStrategy.getDiscount(rule.getDiscountType());
        return discount == null ? "" : discount.getRule(rule);
    }

    /**
     * 批量渲染，并过滤掉渲染为空的项（保持与入参顺序一致）。
     */
    public static List<String> renderAll(List<DiscountRuleDTO> rules) {
        List<String> result = new ArrayList<>();
        if (rules == null) {
            return result;
        }
        for (DiscountRuleDTO rule : rules) {
            String text = render(rule);
            if (!text.isEmpty()) {
                result.add(text);
            }
        }
        return result;
    }

    /* ==================== 解析：规则串 → 规则 ==================== */

    /**
     * 解析单条规则串。
     *
     * @param rule 规则串（展示文案或结构化写法）
     * @return 折扣规则；无法识别时返回 null（调用方决定是跳过还是报错）
     */
    public static DiscountRuleDTO parseRule(String rule) {
        if (rule == null) {
            return null;
        }
        String text = rule.trim();
        if (text.isEmpty()) {
            return null;
        }
        // 1.结构化写法：类型:门槛:折扣值:上限
        Matcher colon = COLON_FORM.matcher(text);
        if (colon.matches()) {
            return structured(colon.group(1), colon.group(2), colon.group(3), colon.group(4));
        }
        // 2.结构化写法：type=..,threshold=..,value=..,max=..
        if (text.contains("type=")) {
            String type = null, threshold = null, value = null, max = null;
            Matcher kv = KV_FIELD.matcher(text);
            while (kv.find()) {
                switch (kv.group(1)) {
                    case "type" -> type = kv.group(2);
                    case "threshold" -> threshold = kv.group(2);
                    case "value" -> value = kv.group(2);
                    case "max" -> max = kv.group(2);
                    default -> { /* 不可能走到 */ }
                }
            }
            return structured(type, threshold, value, max);
        }
        // 3.展示文案：注意顺序，"每满X减Y" 必须先于 "满X减Y"，"满X打Y折" 必须先于 "满X减Y"
        Matcher m = PER_PRICE_FORM.matcher(text);
        if (m.find()) {
            return new DiscountRuleDTO()
                    .setDiscountType(DiscountType.PER_PRICE_DISCOUNT)
                    .setThresholdAmount(yuan2fen(m.group(1)))
                    .setDiscountValue(yuan2fen(m.group(2)))
                    .setMaxDiscountAmount(maxOf(text));
        }
        m = RATE_FORM.matcher(text);
        if (m.find()) {
            return new DiscountRuleDTO()
                    .setDiscountType(DiscountType.RATE_DISCOUNT)
                    .setThresholdAmount(yuan2fen(m.group(1)))
                    // 折扣值 = 折扣率，8折 → 80
                    .setDiscountValue(scale(m.group(2), 1))
                    .setMaxDiscountAmount(maxOf(text));
        }
        m = PRICE_FORM.matcher(text);
        if (m.find()) {
            return new DiscountRuleDTO()
                    .setDiscountType(DiscountType.PRICE_DISCOUNT)
                    .setThresholdAmount(yuan2fen(m.group(1)))
                    .setDiscountValue(yuan2fen(m.group(2)))
                    .setMaxDiscountAmount(0);
        }
        m = NO_THRESHOLD_FORM.matcher(text);
        if (m.find()) {
            return new DiscountRuleDTO()
                    .setDiscountType(DiscountType.NO_THRESHOLD)
                    .setThresholdAmount(0)
                    .setDiscountValue(yuan2fen(m.group(1)))
                    .setMaxDiscountAmount(0);
        }
        return null;
    }

    /**
     * 批量解析，保持顺序并跳过无法识别的项。
     * <p>跳过而不是抛错：规则串是"辅助信息"（权威数据在库里的 coupon 记录），
     * 一条脏数据不应该让整个下单结算失败。</p>
     */
    public static List<DiscountRuleDTO> parseRules(List<String> rules) {
        List<DiscountRuleDTO> result = new ArrayList<>();
        if (rules == null) {
            return result;
        }
        for (String rule : rules) {
            DiscountRuleDTO parsed = parseRule(rule);
            if (parsed != null) {
                result.add(parsed);
            }
        }
        return result;
    }

    /* ==================== 内部工具 ==================== */

    private static DiscountRuleDTO structured(String type, String threshold, String value, String max) {
        DiscountType discountType = type == null ? null : DiscountType.of(Integer.valueOf(type));
        if (discountType == null) {
            return null;
        }
        return new DiscountRuleDTO()
                .setDiscountType(discountType)
                .setThresholdAmount(threshold == null ? 0 : Integer.valueOf(threshold))
                .setDiscountValue(value == null ? 0 : Integer.valueOf(value))
                .setMaxDiscountAmount(max == null ? 0 : Integer.valueOf(max));
    }

    /** "元" → "分" */
    private static int yuan2fen(String yuan) {
        return scale(yuan, 2);
    }

    /** 按 {@code offset} 位小数放大成整数（8.0 折 + offset=1 → 80） */
    private static int scale(String number, int offset) {
        return new BigDecimal(number).movePointRight(offset)
                .setScale(0, RoundingMode.HALF_UP).intValue();
    }

    /** 从展示文案里取"上限X"（元），取不到返回 0（= 不限制） */
    private static int maxOf(String text) {
        Matcher m = MAX_FORM.matcher(text);
        return m.find() ? yuan2fen(m.group(1)) : 0;
    }
}
