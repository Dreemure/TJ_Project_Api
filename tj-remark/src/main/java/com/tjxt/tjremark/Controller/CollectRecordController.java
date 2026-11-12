package com.tjxt.tjremark.Controller;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjremark.Model.Dto.CollectFormDTO;
import com.tjxt.tjremark.Model.Query.CollectPageQuery;
import com.tjxt.tjremark.Model.Vo.CollectVO;
import com.tjxt.tjremark.Service.ICollectRecordService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

/**
 * 当前用户收藏接口，提供收藏、取消和分页查询。
 * <p>用户身份从上下文获取，查询与写入沿用相同业务类型。
 *
 */
@Tag(name = "收藏业务相关接口", description = "收藏、取消收藏、收藏状态查询与我的收藏分页")
@RestController
@RequestMapping("/v2/collects")
@RequiredArgsConstructor
public class CollectRecordController {

    private final ICollectRecordService collectRecordService;

    /**
     * 收藏或取消收藏。
     *
     * <p>同一个接口同时承担"收藏"和"取消收藏"：用请求体里的 {@code collected} 区分，
     * 与点赞的 {@code liked} 完全对称 —— 前端同一个按钮点两次就是"收藏 → 取消收藏"，
     * 拆成 POST/DELETE 反而要求前端自己维护状态。</p>
     *
     * @param collectDTO 收藏表单（bizId / bizType / collected）
     */
    @Operation(summary = "收藏或取消收藏")
    @PostMapping
    public void addCollectRecord(@Valid @RequestBody CollectFormDTO collectDTO) {
        collectRecordService.addCollectRecord(collectDTO);
    }

    /**
     * 查询指定业务id的收藏状态。
     *
     * <p>用于列表页回显：前端把当前页的课程id拼成 {@code bizIds=1,2,3} 一次问回来，
     * 再和返回的集合做 contains 判断，避免每个卡片发一次请求。</p>
     *
     * @param bizIds 待判断的业务id列表
     * @return 当前用户已收藏的业务id集合
     */
    @Operation(summary = "查询指定业务id的收藏状态")
    @GetMapping("/list")
    public Set<Long> isBizCollected(
            @Parameter(description = "业务id列表", required = true, example = "1,2,3")
            @RequestParam("bizIds") List<Long> bizIds) {
        return collectRecordService.isBizCollected(bizIds);
    }

    /**
     * 分页查询我的收藏。
     *
     * <p>{@code bizType} 只影响两件事：过滤哪一类收藏，以及要不要跨服务去补标题与封面
     * （目前只有 COURSE 有对应的下游服务）。为空时按 COURSE 处理，
     * 与收藏接口的默认值保持一致。</p>
     *
     * @param query 分页条件（pageNo / pageSize / bizType）
     * @return 我的收藏分页结果
     */
    @Operation(summary = "分页查询我的收藏")
    @GetMapping("/page")
    public PageDTO<CollectVO> queryMyCollectPage(@Valid CollectPageQuery query) {
        return collectRecordService.queryMyCollectPage(query);
    }
}
