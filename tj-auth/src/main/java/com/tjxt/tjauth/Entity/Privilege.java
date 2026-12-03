package com.tjxt.tjauth.Entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.tjxt.tjauth.Model.Dto.PrivilegeDTO;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 权限实体。
 * 职责：映射 privilege 表，同时承载菜单权限与访问路径权限。
 * 说明：
 *   - 一条记录 = 一条 API 权限规则（method + uri → 所属菜单）
 *   - 审计字段（creater/updater/createTime/updateTime）由 MyBatis-Plus 自动填充：
 *     本表（{@code db/schema.sql} 的 {@code tj_auth.privilege}）的
 *     {@code creater/updater} 是 {@code bigint NOT NULL DEFAULT '0'}（第 194-195 行），
 *     漏注解不会报 1364，而是<b>静默落成 0</b>——记不住这条权限规则是谁建的、谁改的。
 *     注解是填充器的开关：MP 3.5.x 只在字段带 {@code @TableField(fill = ...)} 时
 *     才调用 {@code MetaObjectHandler}（门是 {@code TableInfo.isWithInsertFill()}，
 *     由注解纯推导），没有注解时填充器一次都不执行
 *   - deleted 为逻辑删除标识
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("`privilege`")
public class Privilege implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 主键 */
    @TableId
    private Long id;

    /** 菜单id */
    private Long menuId;

    /** 权限说明 */
    private String intro;

    /** API权限的请求方式 */
    private String method;

    /** API权限的请求路径 */
    private String uri;

    /** 是否是内部接口 */
    private Boolean internal;

    /** 创建时间 */
    private LocalDateTime createTime;

    /** 更新时间 */
    private LocalDateTime updateTime;

    /**
     * 创建者id
     *
     * <p>必须带 {@code fill = FieldFill.INSERT}：没有它 MP 不调用
     * {@code MyBatisAutoFillHandler}，而本列是
     * {@code bigint NOT NULL DEFAULT '0'}（schema 第 194 行），
     * 插入不报错但审计列静默落 0，记不住是谁创建的。</p>
     */
    @TableField(fill = FieldFill.INSERT)
    private Long creater;

    /**
     * 更新者id
     *
     * <p>必须带 {@code fill = FieldFill.INSERT_UPDATE}：没有它插入/更新都不会填
     * （原因同上），本列 {@code bigint NOT NULL DEFAULT '0'}（schema 第 195 行），
     * 于是谁改的都记不住。</p>
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updater;

    /** 部门id */
    private Long depId;

    /** 逻辑删除，默认0 */
    private Integer deleted;

    /**
     * 初始化权限。
     */
    public Privilege() {
    }

    /**
     * 从 DTO 构造实体。
     *
     * @param dto 权限表单数据
     */
    public Privilege(PrivilegeDTO dto) {
        this.id = dto.getId();
        this.menuId = dto.getMenuId();
        this.intro = dto.getIntro();
        this.method = dto.getMethod();
        this.uri = dto.getUri();
        this.internal = dto.getInternal();
    }

    /**
     * 转换为 DTO。
     *
     * @return 权限表单数据
     */
    public PrivilegeDTO toDTO() {
        PrivilegeDTO dto = new PrivilegeDTO();
        dto.setId(id);
        dto.setMenuId(menuId);
        dto.setIntro(intro);
        dto.setMethod(method);
        dto.setUri(uri);
        dto.setInternal(internal);
        return dto;
    }
}
