package com.tjxt.messageservice.Enums;


import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 定义模板状态在业务中的可选值。
 */
@AllArgsConstructor
@Getter
public enum TemplateStatus {

    DRAFT(0, "草稿"),
    IN_SERVICE(1, "使用中"),
    OUT_OF_SERVICE(2, "停用"),
    ;

    private final int value;
    private final String desc;
}
