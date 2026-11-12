package com.tjxt.messagedomain.Enums;

import lombok.Getter;

@Getter
public enum SmsTemplate {

    VERIFY_CODE("短信验证码"),
    ;
    private final String desc;

    SmsTemplate( String desc) {
        this.desc = desc;
    }
}

