package com.tjxt.tjremark.Model.Query;

import com.tjxt.tjcommon.Model.Response.PageQuery;
import com.tjxt.tjmicroservice.Constants.LikeBizType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 我的收藏分页查询条件。
 *
 * <p>继承 tj-common 的 {@link PageQuery}，直接复用 {@code pageNo / pageSize}
 * 以及它们上面的 {@code @Min} 校验（Controller 加 {@code @Valid} 即可生效）。
 * 与 tj-learning 的 {@code NotePageQuery} 是同一写法。</p>
 *
 * <p><b>为什么不放开 {@code PageQuery} 自带的 {@code sortBy}</b>：那个字段最终会拼成
 * SQL 的 order by 列名且不做白名单校验，"我的收藏"也只有一个合理排序
 * （收藏时间倒序，正好走 {@code idx_user_create}），所以 Service 里显式写死排序，
 * 不把排序列暴露给前端。</p>
 *
 * @author 虎哥
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Schema(description = "我的收藏分页查询条件")
public class CollectPageQuery extends PageQuery {

    @Schema(description = "收藏的业务类型，为空时按 COURSE 处理（与收藏接口的默认值一致）",
            example = LikeBizType.COURSE)
    private String bizType;
}
