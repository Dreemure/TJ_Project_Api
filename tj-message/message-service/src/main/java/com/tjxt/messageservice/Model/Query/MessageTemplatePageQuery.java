package com.tjxt.messageservice.Model.Query;

import com.tjxt.tjcommon.Model.Response.PageQuery;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 通知模板查询对象。
 */
@EqualsAndHashCode(callSuper = true)
@Schema(description = "通知模板查询对象")
@Data
public class MessageTemplatePageQuery extends PageQuery {

    private Long thirdPlatformId;

    private Integer status;

    private String keyword;
}
