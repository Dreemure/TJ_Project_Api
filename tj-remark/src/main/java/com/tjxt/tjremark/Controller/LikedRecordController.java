package com.tjxt.tjremark.Controller;

import com.tjxt.tjremark.Model.Dto.LikeRecordFormDTO;
import com.tjxt.tjremark.Service.ILikedRecordService;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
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
 * 当前用户点赞接口，提供点赞、取消及批量状态查询。
 *
 * @author Dream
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
        if (recordDTO.getBizType() == null || !LikeBizType.ALL.contains(recordDTO.getBizType().trim())) {
            throw new BadRequestException("不支持的点赞业务类型");
        }
        likedRecordService.addLikeRecord(recordDTO);
    }

    /**
     * 批量查询当前用户的点赞状态。
     * <p>身份来自上下文，业务类型不能为空；空类型不跨桶查询。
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
        if (type != null && !LikeBizType.ALL.contains(type)) {
            throw new BadRequestException("不支持的点赞业务类型");
        }
        return likedRecordService.isBizLiked(bizIds, type);
    }
}
