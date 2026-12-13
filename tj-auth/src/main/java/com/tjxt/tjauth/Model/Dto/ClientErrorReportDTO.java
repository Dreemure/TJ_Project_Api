package com.tjxt.tjauth.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 前端错误上报请求体。
 * 说明：只接收 message/stack/url 等展示用信息，禁止上报请求体、token、手机号等敏感数据。
 */
@Data
@Schema(description = "前端错误上报请求")
public class ClientErrorReportDTO {

    @Schema(description = "来源应用：portal / admin", example = "portal")
    private String app;

    @Schema(description = "错误级别：error / warn / info，默认 error", example = "error")
    private String level;

    @Schema(description = "错误信息，超过 500 字符截断", example = "Cannot read properties of undefined")
    private String message;

    @Schema(description = "错误堆栈，超过 4000 字符截断")
    private String stack;

    @Schema(description = "出错页面地址，超过 255 字符截断", example = "/course/detail")
    private String url;
}
