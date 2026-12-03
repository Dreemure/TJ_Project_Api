package com.tjxt.tjmedia.Enums;

/**
 * 集中定义文件相关的业务错误。
 */
public interface FileErrorInfo {

    /**
     * 集中定义文件使用的错误提示文案。
     */
    interface Msg {
        String FILE_KEY_TOO_MANY = "文件key不能超过1000";
        String BUCKET_NAME_IS_NULL = "桶名称不能为空";
        String FILE_KEY_IS_NULL = "文件key不能为空";
        String INVALID_FILE_STATUS = "无效的文件状态";

        String FILE_UPLOAD_ERROR = "上传文件失败";


        String MEDIA_APPLY_UPLOAD_ERROR = "申请上传视频失败";
        String MEDIA_UPLOAD_ERROR = "上传视频失败";
        String MEDIA_COMMIT_UPLOAD_ERROR = "确认上传视频失败";
        String MEDIA_DELETE_ERROR = "删除视频失败";
        String MEDIA_QUERY_ERROR = "获取媒资信息异常";

        /* ==================== 阿里云点播相关 ==================== */
        String UPLOAD_ADDRESS_IS_NULL = "点播上传地址解析失败";
        String UPLOAD_AUTH_IS_NULL = "点播上传凭证解析失败";
        String PLAY_KEY_IS_NULL = "点播播放密钥不能为空";
        String PLAY_SIGNATURE_ERROR = "生成播放签名失败";
        String PLAY_URL_NOT_READY = "视频尚未转码完成，暂时无法获取播放地址";

    }
}

