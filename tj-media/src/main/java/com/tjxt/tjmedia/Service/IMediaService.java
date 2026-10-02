package com.tjxt.tjmedia.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjmedia.Entity.Media;
import com.tjxt.tjmedia.Model.Dto.MediaDTO;
import com.tjxt.tjmedia.Model.Dto.MediaUploadResultDTO;
import com.tjxt.tjmedia.Model.Query.MediaQuery;
import com.tjxt.tjmedia.Model.Vo.MediaVO;
import com.tjxt.tjmedia.Model.Vo.VideoPlayVO;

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

    void deleteMedia(String fileId);

    VideoPlayVO getPlaySignatureByMediaId(Long mediaId);

    PageDTO<MediaVO> queryMediaPage(MediaQuery query);
}

