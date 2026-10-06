package com.tjxt.tjremark.Controller;

import com.tjxt.tjremark.Model.Dto.LikeRecordFormDTO;
import com.tjxt.tjremark.Service.ILikedRecordService;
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
 * <p>
 * 点赞记录表 控制器
 * </p>
 *
 * <p><b>路径为什么是 {@code /v2/likes}</b>：老项目是 {@code /likes}。新项目所有业务接口统一
 * 加 {@code /v2} 前缀（见 tj-user 的 {@code /v2/users}、tj-auth 的 {@code /v2/accounts}），
 * 网关侧再做 {@code StripPrefix=1}，所以对外访问是
 * {@code http://网关:10010/remark/v2/likes}（路由 id=remark，见 gateway-service.yaml）。</p>
 *
 * <p><b>返回值为什么是裸类型（{@code void} / {@code Set<Long>}）</b>：tj-common 的
 * {@code WrapperResponseBodyAdvice} 会在网关请求上自动把非 {@code R} 的返回体包成
 * {@code R<T>}，Controller 里再手写 {@code R.ok(...)} 会变成 {@code R<R<T>>}。
 * 与 tj-user 的 Controller 保持同一写法。</p>
 *
 * @author 虎哥
 */
@Tag(name = "点赞业务相关接口", description = "点赞、取消点赞与点赞状态查询")
@RestController
@RequestMapping("/v2/likes")
@RequiredArgsConstructor
public class LikedRecordController {

    private final ILikedRecordService likedRecordService;

    /**
     * 点赞或取消点赞。
     *
     * <p>同一个接口同时承担"点赞"和"取消点赞"：用请求体里的 {@code liked} 区分，
     * 而不是拆成 POST/DELETE 两个路径 —— 老项目如此，前端也按这个契约对接。</p>
     *
     * @param recordDTO 点赞表单（bizId / bizType / liked）
     */
    @Operation(summary = "点赞或取消点赞")
    @PostMapping
    public void addLikeRecord(@Valid @RequestBody LikeRecordFormDTO recordDTO) {
        likedRecordService.addLikeRecord(recordDTO);
    }

    /**
     * 查询指定业务id的点赞状态。
     *
     * <p><b>身份从上下文取</b>：当前登录用户由网关透传的 {@code user-info} 头解析后写入
     * {@code UserContext}，本接口不接收 userId 参数（接收了就等于允许查询别人的点赞状态）。</p>
     *
     * @param bizIds 待判断的业务id列表
     * @return 当前用户已点赞的业务id集合
     */
    @Operation(summary = "查询指定业务id的点赞状态")
    @GetMapping("/list")
    public Set<Long> isBizLiked(
            @Parameter(description = "业务id列表", required = true)
            @RequestParam("bizIds") List<Long> bizIds) {
        return likedRecordService.isBizLiked(bizIds);
    }
}
