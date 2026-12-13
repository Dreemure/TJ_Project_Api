package com.tjxt.tjauth.Model.Vo;

import com.tjxt.tjauth.Entity.ClientErrorLog;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 前端错误日志展示对象。
 */
@Data
@Schema(description = "前端错误日志")
public class ClientErrorLogVO {

    @Schema(description = "主键")
    private Long id;

    @Schema(description = "来源应用：portal / admin")
    private String app;

    @Schema(description = "错误级别")
    private String level;

    @Schema(description = "错误信息")
    private String message;

    @Schema(description = "错误堆栈")
    private String stack;

    @Schema(description = "出错页面地址")
    private String url;

    @Schema(description = "登录用户ID")
    private Long userId;

    @Schema(description = "浏览器 User-Agent")
    private String userAgent;

    @Schema(description = "上报时间")
    private LocalDateTime createdAt;

    public ClientErrorLogVO(ClientErrorLog log) {
        this.id = log.getId();
        this.app = log.getApp();
        this.level = log.getLevel();
        this.message = log.getMessage();
        this.stack = log.getStack();
        this.url = log.getUrl();
        this.userId = log.getUserId();
        this.userAgent = log.getUserAgent();
        this.createdAt = log.getCreatedAt();
    }
}
