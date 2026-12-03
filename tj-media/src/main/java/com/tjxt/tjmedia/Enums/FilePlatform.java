package com.tjxt.tjmedia.Enums;

import com.baomidou.mybatisplus.annotation.EnumValue;
import lombok.Getter;

/**
 * 区分文件使用的存储平台。
 */
@Getter
public enum FilePlatform {

    TENCENT(1, "/img-tx/"),
    ALI(2, "/img-ali/"),
    ;
    @EnumValue
    final int value;
    final String path;

    FilePlatform(int value, String path) {
        this.value = value;
        this.path = path;
    }
}
