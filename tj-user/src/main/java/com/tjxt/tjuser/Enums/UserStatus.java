package com.tjxt.tjuser.Enums;

import com.alibaba.fastjson2.annotation.JSONField;
import com.baomidou.mybatisplus.annotation.EnumValue;
import com.tjxt.tjcommon.Enums.BaseEnum;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjuser.Constants.UserErrorInfo;
import lombok.Getter;

/**
 * 账户状态。
 * <p>值必须与 {@code db/schema.sql} 的 {@code user.status}（tinyint，0-禁用 1-正常）保持一致。</p>
 * <p>为什么 {@code of} 遇到非法值要抛异常、而不是像 {@code CommonStatus} 那样返回 null：
 * 该枚举唯一的外部入口是"修改用户状态"接口，把非法值静默变成 null 会让 update 直接写空值（或触发
 * 数据库非空约束报出难以定位的错误），不如在入口就给出明确的业务提示。</p>
 */
@Getter
public enum UserStatus implements BaseEnum {

    FROZEN(0, "禁止使用"),
    NORMAL(1, "已激活"),
    ;

    /**
     * 与 user.status 列对应的值。
     * <p>可见性刻意保持包级（不加 private）：MyBatis-Plus 的 {@code MybatisEnumTypeHandler}
     * 会按 {@code @EnumValue} 反射读写该字段，包级可见可以少一次 setAccessible 的依赖，
     * 这也是新项目其它枚举（如 tj-learning 的 LessonStatus）的既有写法。</p>
     */
    @JSONField(value = true)
    @EnumValue
    final int value;

    final String desc;

    UserStatus(int value, String desc) {
        this.value = value;
        this.desc = desc;
    }

    /**
     * 按数值转换账户状态。
     *
     * @param value 账户状态值：0-禁用，1-正常
     * @return 对应的枚举
     * @throws BadRequestException 值非法时抛出（提示"用户状态不正确"）
     */
    public static UserStatus of(int value) {
        for (UserStatus status : values()) {
            if (status.value == value) {
                return status;
            }
        }
        throw new BadRequestException(UserErrorInfo.Msg.INVALID_USER_STATUS);
    }
}
