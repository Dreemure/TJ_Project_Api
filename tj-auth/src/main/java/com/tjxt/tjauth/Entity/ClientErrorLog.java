package com.tjxt.tjauth.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 前端错误日志（portal / admin 上报）。
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("client_error_log")
public class ClientErrorLog implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 主键 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 来源应用：portal / admin */
    private String app;

    /** 错误级别：error / warn / info */
    private String level;

    /** 错误信息（最多 500 字符） */
    private String message;

    /** 错误堆栈（最多 4000 字符） */
    private String stack;

    /** 出错页面地址 */
    private String url;

    /** 登录用户ID，未登录为空 */
    private Long userId;

    /** 浏览器 User-Agent */
    private String userAgent;

    /** 上报时间 */
    private LocalDateTime createdAt;
}
