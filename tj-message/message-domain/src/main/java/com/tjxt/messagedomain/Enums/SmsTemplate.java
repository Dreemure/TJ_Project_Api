package com.tjxt.messagedomain.Enums;

import lombok.Getter;

/**
 * 定义短信模板在业务中的可选值。
 */
@Getter
public enum SmsTemplate {

    VERIFY_CODE("短信验证码"),
    ;
    private final String desc;

    SmsTemplate( String desc) {
        this.desc = desc;
    }
}

