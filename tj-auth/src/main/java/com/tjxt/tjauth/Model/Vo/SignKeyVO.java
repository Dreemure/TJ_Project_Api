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

    @Schema(description = "最近一次验签成功时间")
    private LocalDateTime lastUsedTime;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;
}
