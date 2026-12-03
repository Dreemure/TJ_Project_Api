package com.tjxt.tjmedia.Storage;

import lombok.Data;

/**
 * 承载媒资上传结果处理过程中的数据与约定。
 */
@Data
public class MediaUploadResult {

    private String fileId;

    private String mediaUrl;

    private String coverUrl;

    private String requestId;

    private String filename;
}
