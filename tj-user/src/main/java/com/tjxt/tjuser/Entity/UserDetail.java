package com.tjxt.tjuser.Entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.tjxt.tjcommon.Enums.UserType;
import com.tjxt.tjcommon.Security.EncryptedStringTypeHandler;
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
 * 表结构依据 {@code db/schema.sql} 的 {@code tj_user.user_detail}。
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
    @TableField(typeHandler = EncryptedStringTypeHandler.class)
    private String email;

    /**
     * QQ号码
     */
    @TableField(typeHandler = EncryptedStringTypeHandler.class)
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
    @TableField(typeHandler = EncryptedStringTypeHandler.class)
    private String province;

    /**
     * 市
     */
    @TableField(typeHandler = EncryptedStringTypeHandler.class)
    private String city;

    /**
     * 区
     */
    @TableField(typeHandler = EncryptedStringTypeHandler.class)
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
     * 创建时间
     *
     * <p>本表（{@code db/schema.sql} 的 {@code tj_user.user_detail}）
     * <b>有</b> {@code creater/updater} 审计列（第 2599-2600 行），所以下面两个字段上
     * 带了 {@code @TableField(fill = ...)}——MP 3.5.x 只在实体存在
     * {@code @TableField(fill = ...)} 时才调用 {@code MetaObjectHandler}
     * （门是 {@code TableInfo.isWithInsertFill()}，由注解纯推导）。
     * 本列的时间是数据库默认值 {@code DEFAULT CURRENT_TIMESTAMP} 给的，
     * 填充器一旦被上面的注解打开，也会顺手把它一起填上。</p>
     */
    @TableField
    private LocalDateTime createTime;

    /**
     * 更新时间（同上，由 MySQL 的 {@code ON UPDATE CURRENT_TIMESTAMP} 维护）
     */
    @TableField
    private LocalDateTime updateTime;

    /**
     * 创建者id
     *
     * <p>必须带 {@code fill = FieldFill.INSERT}：没有它 MP 不调用
     * {@code MyBatisAutoFillHandler}，而本列是 {@code bigint DEFAULT NULL}
     * （schema 第 2599 行）——插入不报错，但审计列拿不到当前用户，
     * 记不住这份档案是谁创建的。</p>
     */
    @TableField(fill = FieldFill.INSERT)
    private Long creater;

    /**
     * 更新者id
     *
     * <p>必须带 {@code fill = FieldFill.INSERT_UPDATE}：没有它插入/更新都不会填
     * （原因同上），本列 {@code bigint DEFAULT '0'}（schema 第 2600 行），
     * 于是档案被谁改过也记不住。</p>
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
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
    @TableField(exist = false, typeHandler = EncryptedStringTypeHandler.class)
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
