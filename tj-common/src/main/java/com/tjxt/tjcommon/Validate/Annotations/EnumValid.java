package com.tjxt.tjcommon.Validate.Annotations;

import com.tjxt.tjcommon.Validate.EnumValidator;
import com.tjxt.tjcommon.Validate.EnumValueValidator;
import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.*;

/**
 * 状态枚举校验注解。
 * 职责：用于校验字段/参数值是否在指定的枚举值范围内，配合 EnumValidator 和 EnumValueValidator 使用。
 * 使用：@EnumValid(enumeration = {1, 2, 3}, message = "用户类型错误")
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.PARAMETER, ElementType.FIELD, ElementType.METHOD})
@Constraint(validatedBy = {EnumValidator.class, EnumValueValidator.class})
public @interface EnumValid {

    /**
     * 处理消息。
     *
     * @return 生成或查询得到的消息文本
     */
    String message() default "不满足业务条件";

    /**
     * 处理枚举。
     *
     * @return 本次操作返回的业务值
     */
    int[] enumeration() default {};

    /**
     * 处理校验组。
     *
     * @return 解析得到的 Java 类型
     */
    Class<?>[] groups() default {};

    /**
     * 处理payload。
     *
     * @return 解析得到的 Java 类型
     */
    Class<? extends Payload>[] payload() default {};
}
