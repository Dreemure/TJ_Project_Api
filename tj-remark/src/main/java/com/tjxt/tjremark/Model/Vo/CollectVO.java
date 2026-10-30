package com.tjxt.tjremark.Model.Vo;

import com.tjxt.tjmicroservice.Constants.LikeBizType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 收藏信息 VO（我的收藏分页的列表项）。
 *
 * <p><b>为什么 title / coverUrl 不在本服务的库里</b>：collect_record 只存
 * "谁收藏了哪个业务对象"，标题、封面是**业务对象自己的属性**（课程标题在 tj-course 的课程表里）。
 * 冗余一份到收藏表就会带来"课程改名后收藏列表还是旧名字"的一致性问题，
 * 所以这里选择在查询时跨服务补齐（见 {@code CollectRecordServiceImpl#queryMyCollectPage}）。</p>
 *
 * <p><b>取不到时是 null 而不是报错</b>：课程服务不可用时，收藏列表依然要能展示
 * （至少给出 bizId/bizType，前端可自行降级），不能因为下游挂了就让整个分页失败。</p>
 *
 * @author 虎哥
 */
@Data
@Schema(description = "收藏信息")
public class CollectVO {

    @Schema(description = "收藏记录id")
    private Long id;

    @Schema(description = "收藏的业务id，bizType=COURSE 时是课程id")
    private Long bizId;

    @Schema(description = "收藏的业务类型", example = LikeBizType.COURSE)
    private String bizType;

    @Schema(description = "标题，bizType=COURSE 时是课程名称；跨服务查询不到时为 null")
    private String title;

    @Schema(description = "封面url，bizType=COURSE 时是课程封面；跨服务查询不到时为 null")
    private String coverUrl;

    @Schema(description = "收藏时间")
    private LocalDateTime createTime;
}
