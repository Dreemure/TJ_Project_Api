package com.tjxt.tjuser.Entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.tjxt.tjcommon.Enums.UserType;
import com.tjxt.tjcommon.Security.EncryptedStringTypeHandler;
import com.tjxt.tjuser.Enums.UserStatus;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * <p>
 * 学员用户表（账号表，只存"能不能登录"的信息；姓名、头像等档案信息在 user_detail）
 * </p>
 * <p>
 * 表结构依据 {@code db/schema.sql} 的 {@code tj_user.user}：
 * id / username / cell_phone / wx_openid / wx_unionid / password / type / status / 审计四字段。
 * </p>
 *
 * @author Dream
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("user")
public class User implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键
     * <p>schema 中该列是 {@code bigint NOT NULL} 且没有 AUTO_INCREMENT，所以主键策略用
     * {@link IdType#ASSIGN_ID}（雪花）由应用侧生成，不能改成 AUTO。</p>
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 用户名（注册时默认取手机号）
     */
    @TableField
    private String username;

    /**
     * 手机号
     */
    @TableField(value = "cell_phone", typeHandler = EncryptedStringTypeHandler.class)
    private String cellPhone;

    /** 手机号的 HMAC-SHA256 盲索引，用于精确查询且不暴露明文。 */
    @TableField("cell_phone_hash")
    private String cellPhoneHash;

    /** 微信小程序用户标识，同一个小程序内唯一。 */
    @TableField("wx_openid")
    private String wxOpenid;

    /** 微信开放平台标识，未绑定开放平台时为空。 */
    @TableField("wx_unionid")
    private String wxUnionid;

    /**
     * 密码（BCrypt 加密后的密文，永远不存明文）
     */
    @TableField
    private String password;

    /**
     * 账户状态：0-禁用，1-正常
     */
    @TableField
    private UserStatus status;

    /**
     * 用户类型：1-其他员工, 2-普通学员，3-老师
     */
    @TableField
    private UserType type;

    /**
     * 创建时间
     *
     * <p>本表（{@code db/schema.sql} 的 {@code tj_user.user}）<b>有</b>
     * {@code creater/updater} 审计列（第 2531-2532 行，{@code creater bigint DEFAULT NULL}、
     * {@code updater bigint DEFAULT '0'}），所以下面两个字段上带了
     * {@code @TableField(fill = ...)}。MP 3.5.x 只在实体存在
     * {@code @TableField(fill = ...)} 时才会调用 {@code MetaObjectHandler}
     * （门是 {@code TableInfo.isWithInsertFill()/isWithUpdateFill()}，由注解纯推导），
     * 没有注解时填充器<b>根本不会执行</b>——本列的时间靠数据库默认值
     * {@code DEFAULT CURRENT_TIMESTAMP}，而不是靠填充器写进去的。</p>
     */
    @TableField
    private LocalDateTime createTime;

    /**
     * 更新时间（同上：本列由 MySQL 的 {@code ON UPDATE CURRENT_TIMESTAMP} 维护，
     * 填充器只在实体确实有 fill 注解时才会被 MP 调用）
     */
    @TableField
    private LocalDateTime updateTime;

    /**
     * 创建者id
     *
     * <p>必须带 {@code fill = FieldFill.INSERT}：没有它 MP 不调用
     * {@code MyBatisAutoFillHandler}，而本列是 {@code bigint DEFAULT NULL}
     * （schema 第 2531 行）——插入不报错，但审计列静默变 NULL/默认值，
     * 记不住这个账号是谁创建的（谁拉进来的学员/老师）。</p>
     */
    @TableField(fill = FieldFill.INSERT)
    private Long creater;

    /**
     * 修改者id
     *
     * <p>必须带 {@code fill = FieldFill.INSERT_UPDATE}：没有它插入/更新都不会填
     * （原因同上），本列 {@code bigint DEFAULT '0'}（schema 第 2532 行），
     * 于是账号被谁改过（停用/改密/换角色）也记不住。</p>
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updater;
}
