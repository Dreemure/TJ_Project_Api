package com.tjxt.tjremark.Controller;

import com.tjxt.tjremark.Model.Dto.LikeRecordFormDTO;
import com.tjxt.tjremark.Service.ILikedRecordService;
import com.tjxt.tjmicroservice.Constants.LikeBizType;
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
     * <p><b>★ {@code bizType} 决定查哪一个点赞集合</b>：点赞集合按业务类型隔离
     * （{@code likes:set:biz:type:{bizType}:{bizId}}）。不按类型过滤就会把「问题」的赞和
     * 「笔记」的赞混在一起 —— 只要某个笔记 id 恰好等于某个问题 id，就会误亮点赞状态。
     * 因此 {@code bizType} <b>必传</b>；为空/不传时服务层返回<b>空集合</b>并打一条 warn 日志，
     * 刻意不提供"不过滤"的语义（那正是原始 bug）。返回空只是图标不亮，比返回错数据安全，
     * 也不抛异常（调用方只用来回显图标，抛错会把整个列表查询带崩）。
     * gRPC 侧（{@code RemarkService.IsBizLiked}）是同一口径，两条链路不会跑出两种行为。</p>
     *
     * @param bizIds  待判断的业务id列表
     * @param bizType 业务类型（取值见 SDK 的 {@code LikeBizType}：{@code QA} / {@code NOTE}），
     *                <b>必传</b>；为空/不传时返回空集合（不按类型过滤会串数据）
     * @return 当前用户已点赞的业务id集合
     */
    @Operation(summary = "查询指定业务id的点赞状态")
    @GetMapping("/list")
    public Set<Long> isBizLiked(
            @Parameter(description = "业务id列表", required = true)
            @RequestParam("bizIds") List<Long> bizIds,
            @Parameter(description = "业务类型（QA-问答 / NOTE-笔记）；必传，为空/不传时返回空集合"
                    + "（不按类型过滤会把不同类型的同 id 记录混在一起判断）", example = LikeBizType.QA)
            @RequestParam(value = "bizType", required = false) String bizType) {
        // 空串归一成 null：前端"全部"页签常把参数拼成 bizType=，对 String 参数 Spring 绑定出的是 ""。
        // 归一后交给服务层统一判定：服务层对 null 返回空集合并打 warn（见 ILikedRecordService#isBizLiked）。
        // 若把 "" 原样下传，DB 版会生成 eq(biz_type, '')（一条也匹配不到），
        // Redis 版会拼出 likes:set:biz:type::123 这种写入路径永远不会写的怪 key ——
        // 两种表现都是用户看到"点赞态莫名全丢"，所以入口必须先归一。
        // 与 UserInboxQuery 里对空串的处理是同一个理由（数字/布尔转换器返回 null，String 得自己兜）。
        String type = (bizType == null || bizType.isBlank()) ? null : bizType.trim();
        return likedRecordService.isBizLiked(bizIds, type);
    }
}
