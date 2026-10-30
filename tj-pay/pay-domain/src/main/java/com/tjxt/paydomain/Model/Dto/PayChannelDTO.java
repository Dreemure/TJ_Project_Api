package com.tjxt.paydomain.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;
import org.hibernate.validator.constraints.Length;

/**
 * 支付渠道信息。
 *
 * <p>迁移自老项目 {@code com.tianji.pay.sdk.dto.PayChannelDTO}，字段与语义 1:1。
 * 它既是"查询支付渠道列表"的返回对象，也被管理端当成渠道新增/修改**表单**使用
 * （老实现如此），因此这里保留了入库校验注解。</p>
 *
 * <p>为什么校验注解不能省：{@code channelCode} 的 {@code \w{1,30}} 约束决定了渠道码
 * 只能是字母数字下划线——它就是 {@code PayChannel} 枚举名与第三方渠道的匹配键，
 * 放宽会让非法渠道码进入支付链路，直到下单时才失败。</p>
 *
 * <p>没有 {@code @Builder}（老类也没有），需要 setter 逐个赋值；管理端表单反序列化
 * 依赖隐式的无参构造。</p>
 */
@Data
@Schema(description = "支付渠道信息")
public class PayChannelDTO {

    /** 支付渠道id：新增时为 null，由 pay-service 生成 */
    @Schema(description = "支付渠道id")
    private Long id;

    /** 支付渠道名称，仅用于展示 */
    @Schema(description = "支付渠道名称")
    @NotNull(message = "渠道名称不能为空")
    @Length(min = 1, max = 50, message = "渠道名称过长")
    private String name;

    /** 支付渠道编码，唯一标示：必须等于 PayChannel 枚举名（例如 aliPay）才能被支付链路识别 */
    @Schema(description = "支付渠道编码，唯一标示")
    @NotNull(message = "渠道编码不能为空")
    @Pattern(regexp = "\\w{1,30}", message = "渠道编码格式错误")
    private String channelCode;

    /** 渠道优先级，数字越小优先级越高：用于多渠道自动选择 */
    @Schema(description = "渠道优先级，数字越小优先级越高")
    @NotNull(message = "渠道优先级不能为空")
    private Integer channelPriority;

    /** 渠道图标：前端展示用图片地址 */
    @Schema(description = "渠道图标")
    @NotNull(message = "渠道图标不能为空")
    @Length(min = 1, max = 255, message = "渠道图标地址过长")
    private String channelIcon;

    /** 支付渠道状态，1：使用中，2：停用。新增时默认为1 */
    @Schema(description = "支付渠道状态，1：使用中，2：停用。新增时默认为1")
    private Integer status;
}
