package com.tjxt.tjmedia.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjmedia.Entity.Media;
import com.tjxt.tjmedia.Model.Dto.MediaDTO;
import com.tjxt.tjmedia.Model.Dto.MediaUploadResultDTO;
import com.tjxt.tjmedia.Model.Query.MediaQuery;
import com.tjxt.tjmedia.Model.Vo.MediaVO;
import com.tjxt.tjmedia.Model.Vo.VideoPlayVO;

import java.util.List;

/**
 * <p>
 * 媒资表，主要是视频文件 服务类
 * </p>
 */
public interface IMediaService extends IService<Media> {

    /**
     * 为客户端申请媒资上传凭证。
     *
     * @return 生成或查询得到的上传签名
     */
    String getUploadSignature();

    /**
     * 按课程小节查询媒资播放签名。
     *
     * @param fileId 文件ID
     * @return 视频播放
     */
    VideoPlayVO getPlaySignatureBySectionId(Long fileId);

    /**
     * 保存媒资。
     *
     * @param mediaResult 调用方传入的媒资上传结果数据
     * @return 媒资
     */
    MediaDTO save(MediaUploadResultDTO mediaResult);

    /**
     * 处理媒资工作流结果并更新媒资记录。
     *
     * @param media 传入的媒资
     */
    void updateMediaProcedureResult(Media media);

    /**
     * 删除单个媒资：先删云端文件，再删本地记录
     * @param mediaId 媒资id
     */
    void deleteMedia(Long mediaId);

    /**
     * 批量删除媒资：先批量删云端文件，再批量删本地记录
     * @param mediaIds 媒资id集合
     */
    void deleteMedias(List<Long> mediaIds);

    /**
     * 按媒资 ID 获取对应的播放签名。
     *
     * @param mediaId 媒资ID
     * @return 视频播放
     */
    VideoPlayVO getPlaySignatureByMediaId(Long mediaId);

    /**
     * 分页查询媒资。
     *
     * @param query 本次查询使用的筛选条件
     * @return 媒资的分页结果
     */
    PageDTO<MediaVO> queryMediaPage(MediaQuery query);
}

