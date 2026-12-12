package com.tjxt.tjcommon.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 登录用户信息。
 */
@Data
@Schema(description = "登录用户信息")
public class LoginUserDTO {

    @Schema(description = "用户ID")
    private Long userId;

    @Schema(description = "用户类型：1-员工, 2-普通学员, 3-老师")
    private Integer type;

    @Schema(description = "角色ID")
    private Long roleId;

    @Schema(description = "用户角色")
    private String roleName;

    @Schema(description = "是否记住我")
    private Boolean rememberMe;

    @Schema(description = "登录端类型：admin/user", hidden = true)
    private String loginScope;

    @Schema(description = "服务端会话 ID", hidden = true)
    private String sessionId;

    @Schema(description = "通过认证的时间（毫秒）", hidden = true)
    private Long authenticatedAt;

    @Schema(description = "小程序网关委托身份", hidden = true)
    private boolean delegated;

    @Schema(description = "令牌绑定的客户端公钥指纹（cnf.jkt，DPoP）", hidden = true)
    private String dpopJkt;

    @Schema(description = "权限码（来自角色-权限表，签发令牌时写入）", hidden = true)
    private java.util.List<String> permissions;
}
