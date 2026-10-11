package com.tjxt.tjremark.Model.Dto;

import com.tjxt.tjmicroservice.Constants.LikeBizType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 收藏记录表单实体（前端"收藏 / 取消收藏"请求体）。
 *
 * <p><b>为什么只有一个接口、用 {@code collected} 区分收藏与取消</b>：与
 * {@code LikeRecordFormDTO} 的 {@code liked} 完全对称 —— 前端同一个按钮点两次就是
 * "收藏 → 取消收藏"，拆成 POST/DELETE 两个路径反而要求前端自己维护状态；
 * 而且契约已冻结（{@code POST /remark/v2/collects}），必须严格一致。</p>
 *
 * <p><b>为什么 {@code bizType} 是唯一没有 {@code @NotNull} 的字段</b>：契约规定
 * "为空时默认 COURSE"，默认值的归一化放在 Service 里统一做
 * （{@code CollectRecordServiceImpl#normalizeBizType}），这样写库和查分页用的是同一个默认值。
 * {@code bizId} 与 {@code collected} 则必须在入口处拦住：{@code collected} 是
 * {@code Boolean} 包装类型，若前端不传而代码直接参与三元表达式，会拆箱 NPE。</p>
 *
 * @author 虎哥
 */
@Data
@Schema(description = "收藏记录表单实体")
public class CollectFormDTO {

    @Schema(description = "收藏业务id，bizType=COURSE 时是课程id", example = "1")
    @NotNull(message = "业务id不能为空")
    private Long bizId;

    @Schema(description = "收藏业务类型，为空时默认 COURSE", example = LikeBizType.COURSE)
    private String bizType;

    @Schema(description = "是否收藏，true：收藏；false：取消收藏")
    @NotNull(message = "是否收藏不能为空")
    private Boolean collected;
}
