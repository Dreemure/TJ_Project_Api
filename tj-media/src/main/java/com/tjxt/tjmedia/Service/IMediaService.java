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

    String getUploadSignature();

    VideoPlayVO getPlaySignatureBySectionId(Long fileId);

    MediaDTO save(MediaUploadResultDTO mediaResult);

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

    VideoPlayVO getPlaySignatureByMediaId(Long mediaId);

    PageDTO<MediaVO> queryMediaPage(MediaQuery query);
}

