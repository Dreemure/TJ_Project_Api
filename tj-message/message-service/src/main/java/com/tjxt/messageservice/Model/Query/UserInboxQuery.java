package com.tjxt.messageservice.Model.Query;

import com.tjxt.tjcommon.Model.Response.PageQuery;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 收件箱分页查询对象。
 *
 * <p><b>参数名为什么是 {@code read} 而不是 {@code isRead}</b>：接口契约冻结为
 * {@code GET /message/v2/inboxes?type=&read=&pageNo=1&pageSize=10}，属性名即绑定名
 * （GET 查询串由 Spring 的 WebDataBinder 按属性名绑定，不经过 Jackson/fastjson2，
 * 改 {@code @Schema} 的名字没有用）。原来的 {@code isRead} 字段没人对接过（该接口此前只有实现、
 * 没有前端调用），故直接改名，不再保留同义的双字段 —— 两个字段同时存在时，一个传 true 一个传 false
 * 会得到无法预期的结果。</p>
 *
 * <p>空值语义：{@code type=} / {@code read=} 传空串时 Spring 会绑定成 {@code null}，
 * 表示"不过滤"，与前端"全部"页签的语义一致（数字/布尔转换器对空串都返回 null）。</p>
 */
@EqualsAndHashCode(callSuper = true)
@Schema(description = "收件箱分页查询对象")
@Data
public class UserInboxQuery extends PageQuery {

    @Schema(description = "通知类型：0-系统通知，1-笔记通知，2-问答通知，3-其它通知，4-私信；不传=全部")
    private Integer type;

    @Schema(description = "是否已读：true-已读，false-未读；不传=全部")
    private Boolean read;
}
