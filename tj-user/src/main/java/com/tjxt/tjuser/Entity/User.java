package com.tjxt.tjuser.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.tjxt.tjcommon.Enums.UserType;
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
 * 表结构依据 {@code db/schema.sql} 的 {@code tj_user.user}（第 2459 行）：
 * id / username / cell_phone / password / type / status / 审计四字段。
 * </p>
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
    @TableField
    private String cellPhone;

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
     * 创建时间（由 tj-common 的 MyBatisAutoFillHandler 自动填充，无需 FieldFill 注解）
     */
    @TableField
    private LocalDateTime createTime;

    /**
     * 更新时间（同上，自动填充）
     */
    @TableField
    private LocalDateTime updateTime;

    /**
     * 创建者id
     */
    @TableField
    private Long creater;

    /**
     * 修改者id
     */
    @TableField
    private Long updater;
}
