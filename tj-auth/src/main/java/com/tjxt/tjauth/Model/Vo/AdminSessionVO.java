package com.tjxt.tjauth.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 管理端在线会话。前端只需要展示信息，不暴露 Redis key 等内部数据。
 */
@Data
@Schema(description = "管理端在线会话")
public class AdminSessionVO {

    private String id;
    private boolean current;
    private String createdAt;
    private String lastActiveAt;
    private String expiresAt;
    private String ip;
    private String userAgent;
    private String roleName;
}
