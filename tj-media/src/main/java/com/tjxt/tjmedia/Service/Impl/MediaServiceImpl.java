package com.tjxt.tjmedia.Service.Impl;

import com.baomidou.mybatisplus.core.metadata.OrderItem;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.ForbiddenException;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.AssertUtils;
import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjcommon.Utils.BooleanUtils;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.StringUtils;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmedia.Constants.FileErrorInfo;
import com.tjxt.tjmedia.Entity.Media;
import com.tjxt.tjmedia.Enums.FileStatus;
import com.tjxt.tjmedia.Mapper.MediaMapper;
import com.tjxt.tjmedia.Model.Dto.MediaDTO;
import com.tjxt.tjmedia.Model.Dto.MediaUploadResultDTO;
import com.tjxt.tjmedia.Model.Query.MediaQuery;
import com.tjxt.tjmedia.Model.Vo.MediaVO;
import com.tjxt.tjmedia.Model.Vo.VideoPlayVO;
import com.tjxt.tjmedia.Service.IMediaService;
import com.tjxt.tjmedia.Storage.IMediaStorage;
import com.tjxt.tjmedia.Utils.FileAccessGuard;
import com.tjxt.tjmedia.Utils.PlayUrlUtils;
import com.tjxt.tjmicroservice.Client.CourseGrpcClient;
import com.tjxt.tjmicroservice.Client.LearningGrpcClient;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.Course.MediaQuoteDTO;
import com.tjxt.tjmicroservice.Model.Dto.Course.SectionInfoDTO;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static com.tjxt.tjmedia.Constants.FileErrorInfo.MEDIA_NOT_EXISTS;

/**
 * <p>
 * 媒资表，主要是视频文件 服务实现类
 * </p>
 */
@Service
@RequiredArgsConstructor
public class MediaServiceImpl extends ServiceImpl<MediaMapper, Media> implements IMediaService {

    private final IMediaStorage mediaStorage;

    private final CourseGrpcClient courseClient;

    private final LearningGrpcClient learningClient;

    private final UserGrpcClient userClient;

    private final FileAccessGuard fileAccessGuard;

    @Override
    public String getUploadSignature() {
        return mediaStorage.getUploadSignature();
    }

    @Override
    public VideoPlayVO getPlaySignatureBySectionId(Long sectionId) {
        // 1.根据sectionId查询媒课程信息
        SectionInfoDTO sectionInfo = courseClient.sectionInfo(sectionId);
        AssertUtils.isNotNull(sectionInfo, MEDIA_NOT_EXISTS);
        Long courseId = sectionInfo.getCourseId();
        // 2.查询用户课程表，是否是购买过的课程
        Long lessonId = learningClient.isLessonValid(courseId);

        if (lessonId != null) {
            // 2.1.是，查询媒资信息，直接获取签名
            Media media = getById(sectionInfo.getMediaId());
            AssertUtils.isNotNull(media, MEDIA_NOT_EXISTS);
            return buildPlayVO(media.getFileId(), null);
        }
        // 2.2.否，判断课程章节是否免费
        Boolean trailer = sectionInfo.getTrailer();
        if (BooleanUtils.isFalse(trailer)) {
            // 2.3.不免费，抛出异常
            throw new ForbiddenException(FileErrorInfo.MEDIA_NOT_FREE);
        }

        // 3.免费，获取课程信息
        Media media = getById(sectionInfo.getMediaId());
        AssertUtils.isNotNull(media, MEDIA_NOT_EXISTS);
        // 4.获取播放信息（免费试看，带上试看时长）
        return buildPlayVO(media.getFileId(), sectionInfo.getFreeDuration());
    }

    @Override
    public VideoPlayVO getPlaySignatureByMediaId(Long mediaId) {
        // 1.根据id查询媒资信息
        Media media = getById(mediaId);
        AssertUtils.isNotNull(media, MEDIA_NOT_EXISTS);
        // 2.获取播放信息
        return buildPlayVO(media.getFileId(), null);
    }

    /**
     * 组装播放信息：鉴权串 + 拼好的完整播放地址。
     * <p>先取签名（内部会回查点播并把播放地址写入缓存），再取基础地址并拼接，
     * 这样一次播放请求最多只回查点播一次。</p>
     *
     * @param fileId     视频唯一标识
     * @param freeExpire 试看时长（分钟），null 表示完整播放
     */
    private VideoPlayVO buildPlayVO(String fileId, Integer freeExpire) {
        String signature = mediaStorage.getPlaySignature(fileId, UserContext.getUser(), freeExpire);
        String baseUrl = mediaStorage.getBasePlayUrl(fileId);
        VideoPlayVO vo = new VideoPlayVO();
        vo.setFileId(fileId);
        vo.setSignature(signature);
        // 完整可播放地址：前端直接用，无需自己拼签名
        vo.setMediaUrl(PlayUrlUtils.buildPlayableUrl(baseUrl, signature));
        return vo;
    }

    @Override
    public PageDTO<MediaVO> queryMediaPage(MediaQuery query) {
        // 1.分页条件
        Page<Media> mediaPage = new Page<>(query.getPageNo(), query.getPageSize());
        if (StringUtils.isNotBlank(query.getSortBy())) {
            OrderItem orderItem = new OrderItem();
            orderItem.setColumn(query.getSortBy());
            orderItem.setAsc(!Boolean.FALSE.equals(query.getIsAsc()));
            mediaPage.addOrder(orderItem);
        }
        // 2.分页搜索
        lambdaQuery()
                .like(StringUtils.isNotBlank(query.getName()), Media::getFilename, query.getName())
                .page(mediaPage);
        // 3.解析数据
        List<Media> records = mediaPage.getRecords();
        if (CollUtils.isEmpty(records)) {
            return PageDTO.empty(mediaPage);
        }
        List<Long> ids = new ArrayList<>(records.size());
        Set<Long> createIds = new HashSet<>();
        for (Media m : records) {
            ids.add(m.getId());
            createIds.add(m.getCreater());
        }
        createIds.remove(0L);
        // 4.查询引用次数
        List<MediaQuoteDTO> mediaQuoteDTOS = courseClient.mediaUserInfo(ids);
        AssertUtils.isNotEmpty(mediaQuoteDTOS, FileErrorInfo.MEDIA_QUOTE_NOT_EXISTS);
        Map<Long, Integer> quoteMap = mediaQuoteDTOS
                .stream()
                .collect(Collectors.toMap(MediaQuoteDTO::getMediaId, MediaQuoteDTO::getQuoteNum));

        // 5.查询创建者信息
        Map<Long, String> userMap = null;
        if (CollUtils.isNotEmpty(createIds)) {
            List<UserDTO> users = userClient.queryUserByIds(createIds);
            AssertUtils.isNotEmpty(users, FileErrorInfo.USER_NOT_EXISTS);
            userMap = users.stream().collect(Collectors.toMap(UserDTO::getId, UserDTO::getName));
        }
        // 6.数据转换
        List<MediaVO> list = new ArrayList<>(records.size());
        for (Media m : records) {
            MediaVO v = BeanUtils.copyBean(m, MediaVO.class);
            v.setUseTimes(quoteMap.get(m.getId()));
            if (userMap != null) {
                v.setCreater(userMap.get(m.getCreater()));
            }
            list.add(v);
        }
        return new PageDTO<>(mediaPage.getTotal(), mediaPage.getPages(), list);
    }

    @Override
    public MediaDTO save(MediaUploadResultDTO result) {
        // 1.查询视频信息
        List<Media> list = mediaStorage.queryMediaInfos(result.getFileId());
        AssertUtils.isNotEmpty(list, MEDIA_NOT_EXISTS);
        // 2.判断是否存在，幂等处理
        Media media = lambdaQuery().eq(Media::getFileId, result.getFileId()).one();
        if (media != null) {
            // 已经存在并且处理过
            return BeanUtils.copyBean(media, MediaDTO.class);
        }
        // 3.查询视频信息
        media = list.get(0);
        // 4.登记归属：直传后由登录用户登记，写入当前用户 id；回调登记拿不到用户时留空
        media.setUserId(UserContext.getUser());
        // 5.直接保存数据库
        save(media);
        return BeanUtils.copyBean(media, MediaDTO.class);
    }

    @Override
    public void updateMediaProcedureResult(Media media) {
        // 1.查询fileId是否已经存在
        Media old = lambdaQuery().eq(Media::getFileId, media.getFileId()).one();
        if (old == null) {
            // 2.如果不存在，新增
            save(media);
            return;
        }
        // 3.存在则更新：点播没返回的字段沿用库中原值，避免把已有数据覆盖成空
        // 注意：状态以传入值为准（回写的是点播的真实状态），传入为空才保留原状态
        FileStatus status = media.getStatus() != null ? media.getStatus() : old.getStatus();
        String coverUrl = StringUtils.isNotBlank(media.getCoverUrl()) ? media.getCoverUrl() : old.getCoverUrl();
        String mediaUrl = StringUtils.isNotBlank(media.getMediaUrl()) ? media.getMediaUrl() : old.getMediaUrl();
        Float duration = media.getDuration() != null && media.getDuration() > 0
                ? media.getDuration() : old.getDuration();
        Long size = media.getSize() != null && media.getSize() > 0 ? media.getSize() : old.getSize();
        lambdaUpdate()
                .set(Media::getStatus, status)
                .set(Media::getCoverUrl, coverUrl)
                .set(Media::getMediaUrl, mediaUrl)
                .set(Media::getDuration, duration)
                .set(Media::getSize, size)
                .eq(Media::getId, old.getId())
                .update();
    }

    @Override
    @Transactional
    public void deleteMedia(Long mediaId) {
        // 1.查询媒资
        Media media = getById(mediaId);
        AssertUtils.isNotNull(media, MEDIA_NOT_EXISTS);
        // 2.校验归属：员工可删全部，其他人只能删自己的，无归属的仅员工可删
        fileAccessGuard.requireDelete(media.getUserId());
        // 3.校验课程引用：已被课程引用的媒资拒绝删除（前后端双重兜底）
        assertNotQuoted(List.of(mediaId));
        // 4.先删云端文件：失败会抛异常，本地记录保留，可重试
        mediaStorage.deleteFile(media.getFileId());
        // 5.删除本地记录
        removeById(mediaId);
    }

    @Override
    @Transactional
    public void deleteMedias(List<Long> mediaIds) {
        if (CollUtils.isEmpty(mediaIds)) {
            return;
        }
        // 1.查询待删除的媒资
        List<Media> mediaList = listByIds(mediaIds);
        if (CollUtils.isEmpty(mediaList)) {
            return;
        }
        // 2.逐条校验归属，任一越权直接拒绝，此时还没删云端
        mediaList.forEach(media -> fileAccessGuard.requireDelete(media.getUserId()));
        // 3.批量校验课程引用：任一被引用则整批拒绝，不删云端也不删库
        List<Long> existingIds = mediaList.stream().map(Media::getId).toList();
        assertNotQuoted(existingIds);
        // 4.批量删除云端文件（内部按点播单次 20 个的上限分批）
        List<String> fileIds = mediaList.stream()
                .map(Media::getFileId)
                .filter(StringUtils::isNotBlank)
                .toList();
        mediaStorage.deleteFiles(fileIds);
        // 5.批量删除本地记录
        removeByIds(existingIds);
    }

    /**
     * 校验待删除媒资是否仍被课程引用。
     * <p>远程引用查询不可用时采用保守拒绝（不盲删），防止把在线课程正在使用的视频删掉。</p>
     */
    private void assertNotQuoted(List<Long> mediaIds) {
        List<MediaQuoteDTO> quotes = courseClient.mediaUserInfo(mediaIds);
        AssertUtils.isNotEmpty(quotes, FileErrorInfo.MEDIA_QUOTE_NOT_EXISTS);
        long quotedCount = quotes.stream()
                .filter(q -> q.getQuoteNum() != null && q.getQuoteNum() > 0)
                .count();
        if (quotedCount > 0) {
            String message = mediaIds.size() == 1
                    ? FileErrorInfo.MEDIA_IN_USE
                    : "所选视频中有 " + quotedCount + " 个已被课程引用，不能删除";
            throw new BadRequestException(message);
        }
    }
}
