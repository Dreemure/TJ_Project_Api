package com.tjxt.tjauth.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 请求签名的公开密钥。
 *
 * <p>对应 {@code user_sign_key} 表（建表脚本 {@code db/migration/V1__user_sign_key.sql}）。
 * 协议见 {@code docs/request-signing.md}。</p>
 *
 * <p><b>只存公钥</b>：私钥在客户端生成并保存在本地，永远不上传。
 * 服务端拿到公钥只能"验签"，不能"伪造签名" —— 这正是选非对称（ES256）
 * 而不是 HMAC 的原因：HMAC 要求服务端持有与客户端相同的密钥，
 * 一旦服务端被拖库，攻击者就能伪造任意用户的签名。</p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("user_sign_key")
public class UserSignKey implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 主键 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 密钥标识（客户端生成）。
     * <p>验签时按它查公钥，所以**必须全局唯一**（表上有唯一索引）。
     */
    private String keyId;

    /** 所属用户id */
    private Long userId;

    /** 公开密钥：SPKI(DER) 的 Base64url 编码（无 padding） */
    private String publicKey;

    /** 算法标识，当前固定 {@code ES256} */
    private String algorithm;

    /** 状态：1 启用，0 停用（停用后验签直接拒绝） */
    private Integer status;

    /** 最近一次验签成功时间（用于识别长期未使用的密钥，便于清理） */
    private LocalDateTime lastUsedTime;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    /** 逻辑删除 */
    private Integer deleted;
}
