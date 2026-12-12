package com.tjxt.tjmedia.Controller;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjmedia.Model.Dto.MediaDTO;
import com.tjxt.tjmedia.Model.Dto.MediaUploadResultDTO;
import com.tjxt.tjmedia.Model.Query.MediaQuery;
import com.tjxt.tjmedia.Model.Vo.MediaVO;
import com.tjxt.tjmedia.Model.Vo.VideoPlayVO;
import com.tjxt.tjmedia.Service.IMediaService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * <p>
 * 媒资表，主要是视频文件 前端控制器
 * </p>
 */
@RestController
@RequestMapping("/v2/medias")
@Tag(name = "媒资管理相关接口")
@RequiredArgsConstructor
public class MediaController {

    private final IMediaService mediaService;

    /**
     * 分页搜索已上传媒资信息。
     *
     * @param query 本次查询使用的筛选条件
     * @return 媒资的分页结果
     */
    @Operation(summary = "分页搜索已上传媒资信息")
    @GetMapping
    public PageDTO<MediaVO> queryMediaPage(MediaQuery query) {
        return mediaService.queryMediaPage(query);
    }

    /**
     * 上传视频后保存媒资信息。
     *
     * @param result 调用方传入的媒资上传结果数据
     * @return 媒资
     */
    @Operation(summary = "上传视频后保存媒资信息")
    @PostMapping
    public MediaDTO saveMedia(@RequestBody MediaUploadResultDTO result) {
        return mediaService.save(result);
    }

    /**
     * 获取上传视频的授权签名。
     *
     * @return 生成或查询得到的上传签名
     */
    @Operation(summary = "获取上传视频的授权签名")
    @GetMapping("/signature/upload")
    public String getUploadSignature() {
        return mediaService.getUploadSignature();
    }

    /**
     * 获取播放视频的授权签名。
     *
     * @param sectionId 小节id
     * @return 视频播放
     */
    @Operation(summary = "获取播放视频的授权签名")
    @GetMapping("/signature/play")
    public VideoPlayVO getPlaySignature(
            @Parameter(description = "小节id", example = "1", required = true)
            @RequestParam("sectionId") Long sectionId) {
        return mediaService.getPlaySignatureBySectionId(sectionId);
    }

    /**
     * 管理端获取预览视频的授权签名。
     *
     * @param mediaId 媒资id
     * @return 视频播放
     */
    @Operation(summary = "管理端获取预览视频的授权签名")
    @GetMapping("/signature/preview")
    public VideoPlayVO getPreviewSignature(
            @Parameter(description = "媒资id", example = "1", required = true)
            @RequestParam("mediaId") Long mediaId) {
        return mediaService.getPlaySignatureByMediaId(mediaId);
    }

    /**
     * 删除媒资视频。
     *
     * @param mediaId 媒资id
     */
    @Operation(summary = "删除媒资视频")
    @DeleteMapping("{mediaId}")
    @PreAuthorize("isAuthenticated()")
    public void deleteMedia(
            @Parameter(description = "媒资id", example = "1", required = true)
            @PathVariable("mediaId") Long mediaId) {
        mediaService.deleteMedia(mediaId);
    }

    /**
     * 批量删除媒资视频。
     *
     * @param mediaIds 媒资id集合，例如1,2,3
     */
    @Operation(summary = "批量删除媒资视频")
    @DeleteMapping
    @PreAuthorize("isAuthenticated()")
    public void deleteMedias(
            @Parameter(description = "媒资id集合，例如1,2,3", required = true)
            @RequestParam("ids") List<Long> mediaIds) {
        mediaService.deleteMedias(mediaIds);
    }
}
