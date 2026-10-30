package com.tjxt.tjauth.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;

/**
 * 账户-角色关联实体。
 * 职责：映射 account_role 表，表示"账户"与"角色"的多对多关系。
 * 说明：一个账户可以绑定多个角色；一个角色可以被多个账户绑定。
 */
@Data
@EqualsAndHashCode(callSuper = false) // 让 Lombok 自动生成 equals() 和 hashCode() 方法，并通过 callSuper 控制是否把父类字段/父类实现考虑进去
@Accessors(chain = true) // 配置 Lombok 生成 setter 的风格。chain = true：生成的 setter 返回当前对象 this，而不是 void
@TableName("account_role")
public class AccountRole implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 主键 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 账户id */
    private Long accountId;

    /** 角色id */
    private Long roleId;
}
