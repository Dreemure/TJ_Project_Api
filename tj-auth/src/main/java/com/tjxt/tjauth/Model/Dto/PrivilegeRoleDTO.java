package com.tjxt.tjauth.Model.Dto;

import lombok.Data;

import java.util.Set;

/**
 * 在业务层与调用方之间传递权限角色数据。
 */
@Data
public class PrivilegeRoleDTO {
    private Long id;
    private String antPath;
    private Boolean internal;
    private Set<Long> roles;
}

