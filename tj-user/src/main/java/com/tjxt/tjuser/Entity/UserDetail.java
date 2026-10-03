package com.tjxt.tjuser.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.tjxt.tjcommon.Enums.UserType;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * <p>
 * 教师/员工/学员详情表（档案信息），与 {@link User} 是 1:1，主键共用同一个用户id
 * </p>
 * <p>
 * 表结构依据 {@code db/schema.sql} 的 {@code tj_user.user_detail}（第 2517 行）。
 * </p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("user_detail")
public class UserDetail implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 关联用户id
     * <p>{@link IdType#NONE}：id 完全由业务侧跟着 {@link User} 的主键写入
     * （老代码 {@code detail.setId(user.getId())}），不交给 MyBatis-Plus 生成。</p>
     */
    @TableId(value = "id", type = IdType.NONE)
    private Long id;

    /**
     * 用户类型：1-员工, 2-普通学员，3-老师
     */
    @TableField
    private UserType type;

    /**
     * 名字
     */
    @TableField
    private String name;

    /**
     * 性别：0-男性，1-女性
     */
    @TableField
    private Integer gender;

    /**
     * 头像地址
     */
    @TableField
    private String icon;

    /**
     * 邮箱
     */
    @TableField
    private String email;

    /**
     * QQ号码
     */
    @TableField
    private String qq;

    /**
     * 生日
     */
    @TableField
    private LocalDate birthday;

    /**
     * 岗位
     */
    @TableField
    private String job;

    /**
     * 省
     */
    @TableField
    private String province;

    /**
     * 市
     */
    @TableField
    private String city;

    /**
     * 区
     */
    @TableField
    private String district;

    /**
     * 个人介绍
     */
    @TableField
    private String intro;

    /**
     * 形象照地址
     */
    @TableField
    private String photo;

    /**
     * 角色id
     */
    @TableField
    private Long roleId;

    /**
     * 购买课程数量，学生才有该字段信息
     * <p>老项目实体漏了这一列（schema 第 2533 行有），学员分页 VO 要用，这里补齐。</p>
     */
    @TableField
    private Integer courseAmount;

    /**
     * 创建时间（由 tj-common 的 MyBatisAutoFillHandler 自动填充）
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
     * 更新者id
     */
    @TableField
    private Long updater;

    /**
     * 部门id
     */
    @TableField
    private Long depId;

    /**
     * 手机号：{@code user} 表的列，本身不在 user_detail 中，
     * 由 UserDetailMapper.xml 的 {@code user u LEFT JOIN user_detail ud} 查出来承接。
     */
    @TableField(exist = false)
    private String cellPhone;

    /**
     * 用户名：同上，来自 join 出来的 {@code user} 表，不是 user_detail 的列。
     */
    @TableField(exist = false)
    private String username;

    /**
     * 账户状态：同上，来自 join 出来的 {@code user} 表，不是 user_detail 的列。
     * <p>用 {@code Integer} 而不是枚举，是为了让 join 结果里 status 缺失（LEFT JOIN 未命中）时能表达 null。</p>
     */
    @TableField(exist = false)
    private Integer status;
}
