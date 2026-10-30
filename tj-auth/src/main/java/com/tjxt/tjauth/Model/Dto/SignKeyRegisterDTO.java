package com.tjxt.tjauth.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 登记请求签名公钥的参数。
 *
 * <p>协议见 {@code docs/request-signing.md}。客户端**本地生成密钥对**，
 * 只把公钥传上来 —— 私钥永不离开设备。</p>
 */
@Data
@Schema(description = "登记请求签名公钥")
public class SignKeyRegisterDTO {

    /**
     * 密钥标识。
     * <p>由客户端生成，服务端按它查公钥，所以必须全局唯一。
     * 限制字符集是为了避免出现难以在 HTTP 头里传输、或与日志格式冲突的字符
     * （它会出现在 `X-Tj-Key-Id` 头里）。
     */
    @Schema(description = "密钥标识（客户端生成的随机串）", example = "k_7f3a91c2e5b84d60")
    @NotBlank(message = "keyId 不能为空")
    @Size(min = 8, max = 64, message = "keyId 长度需在 8~64 之间")
    @Pattern(regexp = "^[A-Za-z0-9_-]+$", message = "keyId 只允许字母、数字、下划线与连字符")
    private String keyId;

    /**
     * 公钥：SPKI(DER) 的 Base64url 编码（无 padding）。
     *
     * <p>用 SPKI 而不是裸的坐标点：SPKI 自带曲线标识（P-256）与算法参数，
     * 服务端不需要额外约定"这是哪条曲线"。Base64url 无 padding 是因为它要放进 HTTP 头。</p>
     */
    @Schema(description = "公开密钥，SPKI(DER) 的 Base64url（无 padding）")
    @NotBlank(message = "公钥不能为空")
    @Size(max = 512, message = "公钥长度超出上限")
    @Pattern(regexp = "^[A-Za-z0-9_-]+$", message = "公钥必须是 Base64url（无 padding）编码")
    private String publicKey;

    /** 算法标识，留空按 ES256 处理（当前唯一支持的算法） */
    @Schema(description = "算法，默认 ES256", example = "ES256")
    private String algorithm;
}
