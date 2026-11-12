package com.tjxt.tjcourse.Service.Impl;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcourse.Constants.CourseStatus;
import com.tjxt.tjcourse.Mapper.CourseQueryMapper;
import com.tjxt.tjcourse.Model.Dto.CoursePageQuery;
import com.tjxt.tjcourse.Model.Query.CoursePageRow;
import com.tjxt.tjcourse.Model.Vo.CoursePageVO;
import com.tjxt.tjcourse.Model.Vo.NameExistVO;
import com.tjxt.tjcourse.Service.CourseQueryService;
import com.tjxt.tjcourse.Service.CourseDraftQueryService;
import com.tjxt.tjmicroservice.Client.TradeGrpcClient;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 课程读模型服务。
 *
 * <p>查询 SQL 和 DTO 映射集中在 QueryMapper，服务只负责选择读表和补充跨服务只读数据。</p>
 */
@Service
public class CourseQueryServiceImpl implements CourseQueryService {

    private final CourseQueryMapper queryMapper;
    private final UserGrpcClient userClient;
    private final TradeGrpcClient tradeClient;
    private final CourseDraftQueryService draftQueryService;

    public CourseQueryServiceImpl(CourseQueryMapper queryMapper,
                                  UserGrpcClient userClient,
                                  TradeGrpcClient tradeClient,
                                  CourseDraftQueryService draftQueryService) {
        this.queryMapper = queryMapper;
        this.userClient = userClient;
        this.tradeClient = tradeClient;
        this.draftQueryService = draftQueryService;
    }

    @Override
    @Transactional(readOnly = true)
    public PageDTO<CoursePageVO> queryPage(CoursePageQuery query) {
        boolean draft = CourseStatus.NO_UP_SHELF.getStatus().equals(query.getStatus())
                || CourseStatus.DOWN_SHELF.getStatus().equals(query.getStatus());
        Page<CoursePageRow> page = query.toMpPage();
        page = draft
                ? queryMapper.selectDraftPage(page, query)
                : queryMapper.selectPublishedPage(page, query);

        if (page.getRecords() == null || page.getRecords().isEmpty()) {
            return PageDTO.empty(page);
        }

        List<Long> updaterIds = page.getRecords().stream()
                .map(CoursePageRow::getUpdater)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, String> updaterNames = updaterIds.isEmpty()
                ? new HashMap<>()
                : userClient.queryUserByIds(updaterIds).stream()
                .collect(Collectors.toMap(UserDTO::getId, UserDTO::getName, (left, right) -> left));

        List<Long> courseIds = page.getRecords().stream()
                .map(CoursePageRow::getId)
                .toList();
        Map<Long, Integer> sold = tradeClient.countEnrollNumOfCourse(courseIds);

        Function<CoursePageRow, CoursePageVO> mapper = row -> {
            CoursePageVO vo = new CoursePageVO();
            vo.setId(row.getId());
            vo.setVersion(row.getVersion());
            vo.setName(row.getName());
            vo.setPrice(row.getPrice());
            vo.setCoverUrl(row.getCoverUrl());
            vo.setCategories(row.getCategories());
            vo.setSections(row.getSections());
            vo.setSold(sold.getOrDefault(row.getId(), 0));
            vo.setScore(row.getScore());
            vo.setStatus(row.getStatus());
            vo.setUpdaterName(updaterNames.get(row.getUpdater()));
            vo.setUpdateTime(row.getUpdateTime());
            vo.setStep(row.getStep());
            vo.setPublishTime(row.getPublishTime());
            vo.setPurchaseEndTime(row.getPurchaseEndTime());
            return vo;
        };
        return PageDTO.of(page, mapper);
    }

    @Override
    @Transactional(readOnly = true)
    public NameExistVO checkName(String name, Long id) {
        if (queryMapper.countPublishedByName(name, id) > 0) {
            return NameExistVO.EXISTED;
        }
        return draftQueryService.checkName(name, id);
    }
}
