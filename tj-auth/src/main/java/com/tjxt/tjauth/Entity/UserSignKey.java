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
 * <p>对应 {@code user_sign_key} 表（建表语句在 {@code db/schema.sql} 的 tj_auth 段 ——
 * 本项目不维护增量迁移脚本，整库结构以那份文件为唯一事实来源）。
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

    /**
     * 最近一次验签成功时间。
     *
     * <p>⚠️ **当前恒为 null**：本列只建了结构、没有任何写入路径（全仓只有读）。
     * 验签在网关做，而网关不写 auth 的库，所以要落地必须先搭一条
     * 网关→Redis→auth 定时回写的链路；详见 {@code db/schema.sql} 里该列的注释。
     * 在此之前该字段只是**保留给将来的运维视图**，不能用来判断密钥是否闲置。</p>
     */
    private LocalDateTime lastUsedTime;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    /** 逻辑删除 */
    private Integer deleted;
}
