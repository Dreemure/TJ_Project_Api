package com.tjxt.tjauth.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 签名密钥的对外视图。
 *
 * <p>刻意**只暴露必要字段**：公钥本身可以给（它本来就是公开的），
 * 但 {@code deleted} 这类内部字段不出去，避免调用方依赖实现细节。</p>
 */
@Data
@Schema(description = "签名密钥信息")
public class SignKeyVO {

    @Schema(description = "密钥标识")
    private String keyId;

    @Schema(description = "所属用户id")
    private Long userId;

    @Schema(description = "公开密钥（SPKI/DER 的 Base64url）")
    private String publicKey;

    @Schema(description = "算法")
    private String algorithm;

    @Schema(description = "状态：1启用，0停用")
    private Integer status;

    /**
     * 最近一次验签成功时间。
     *
     * <p>⚠️ **当前恒为 null**：{@code user_sign_key.last_used_time} 没有任何写入路径
     * （验签在网关做，网关不写 auth 的库），该字段是**保留给将来运维视图**的占位。
     * 调用方不要用它判断"某把密钥是不是闲置"，否则每把都会显示成"从未使用"。</p>
     */
    @Schema(description = "最近一次验签成功时间。⚠️ 当前恒为 null（该列尚无写入路径，保留字段），不要据此判断密钥是否闲置")
    private LocalDateTime lastUsedTime;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;
}
