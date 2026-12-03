package com.tjxt.tjcommon.Enums;

import com.baomidou.mybatisplus.annotation.EnumValue;
import com.tjxt.tjcommon.Constants.ErrorInfo;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import lombok.Getter;

/**
 * 定义用户类型在业务中的可选值。
 */
@Getter
public enum UserType implements BaseEnum{
    STAFF(1, "其他员工"),
    STUDENT(2, "学生"),
    TEACHER(3, "老师"),
    ;
    @EnumValue
    int value;
    String desc;

    UserType(int value, String desc) {
        this.value = value;
        this.desc = desc;
    }

    /**
     * 解析用户类型。
     *
     * @param value 传入的值
     * @return 用户类型
     */
    public static UserType of(int value) {
        for (UserType type : UserType.values()) {
            if (type.getValue() == value) {
                return type;
            }
        }
        throw new BadRequestException(ErrorInfo.Msg.INVALID_USER_TYPE);
    }
}
