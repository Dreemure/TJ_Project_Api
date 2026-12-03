package com.tjxt.tjmedia.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 媒体上传的结果。
 */
@Data
@Schema(description = "媒体上传的结果")
public class MediaUploadResultDTO {

    @Schema(description = "文件在云端的唯一标示", example = "387702302659783576")
    private String fileId;

}
