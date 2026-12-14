package com.tjxt.tjlearning.Service.Impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.OrderItem;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper;
import com.tjxt.tjcommon.Constants.Constant;
import com.tjxt.tjcommon.Constants.MqConstants;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.*;
import com.tjxt.tjlearning.Entity.Note;
import com.tjxt.tjlearning.Mapper.NoteMapper;
import com.tjxt.tjlearning.Model.Dto.NoteFormDTO;
import com.tjxt.tjlearning.Model.Query.NoteAdminPageQuery;
import com.tjxt.tjlearning.Model.Query.NotePageQuery;
import com.tjxt.tjlearning.Model.Vo.NoteAdminDetailVO;
import com.tjxt.tjlearning.Model.Vo.NoteAdminVO;
import com.tjxt.tjlearning.Model.Vo.NoteVO;
import com.tjxt.tjlearning.Service.INoteService;
import com.tjxt.tjmicroservice.Cache.CategoryCache;
import com.tjxt.tjmicroservice.Client.CourseGrpcClient;
import com.tjxt.messageapi.Client.MessageGrpcClient;
import com.tjxt.tjmicroservice.Client.RemarkGrpcClient;
import com.tjxt.tjmicroservice.Constants.InboxJumpType;
import com.tjxt.tjmicroservice.Constants.InboxNoticeType;
import com.tjxt.tjmicroservice.Client.SearchGrpcClient;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import com.tjxt.tjmicroservice.Constants.LikeBizType;
import com.tjxt.tjmicroservice.Model.Dto.Course.CataSimpleInfoDTO;
import com.tjxt.tjmicroservice.Model.Dto.Course.CourseFullInfoDTO;
import com.tjxt.tjmicroservice.Model.Dto.Course.CourseSimpleInfoDTO;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;

/**
 * <p>
 * 服务实现类
 * </p>
 */
@Slf4j
@Service
public class NoteServiceImpl extends ServiceImpl<NoteMapper, Note> implements INoteService {

    private final CourseGrpcClient courseClient;
    private final SearchGrpcClient searchClient;
    private final UserGrpcClient userClient;
    /** 点赞状态查询走 remark 的 gRPC（与 InteractionReplyServiceImpl 用法一致） */
    private final RemarkGrpcClient remarkClient;
    private final StreamMqHelper mqHelper;

    /** 投递站内通知（"有人采集了你的笔记"），message-api 自动装配 */
    private final MessageGrpcClient messageClient;
    private final CategoryCache categoryCache;

    /** 虚拟线程执行器：承载分页聚合时的多服务并发扇出 */
    private final Executor virtualThreadExecutor;

    public NoteServiceImpl(
            CourseGrpcClient courseClient,
            SearchGrpcClient searchClient,
            UserGrpcClient userClient,
            RemarkGrpcClient remarkClient,
            StreamMqHelper mqHelper,
            MessageGrpcClient messageClient,
            CategoryCache categoryCache,
            @Qualifier("virtualThreadExecutor") Executor virtualThreadExecutor) {
        this.courseClient = courseClient;
        this.searchClient = searchClient;
        this.userClient = userClient;
        this.remarkClient = remarkClient;
        this.mqHelper = mqHelper;
        this.messageClient = messageClient;
        this.categoryCache = categoryCache;
        this.virtualThreadExecutor = virtualThreadExecutor;
    }

    @Override
    @Transactional
    public void saveNote(NoteFormDTO noteDTO) {
        Long userId = UserContext.getUser();
        // 1.数据转换
        Note note = BeanUtils.toBean(noteDTO, Note.class);
        // 2.获取用户
        note.setUserId(userId);
        note.setAuthorId(userId);
        // 3.保存
        save(note);
        // 4.发送mq消息
        mqHelper.send(MqConstants.Binding.WRITE_NOTE_OUT, userId);
    }

    @Override
    @Transactional
    public void gatherNote(Long id) {
        // 1.获取用户
        Long userId = UserContext.getUser();
        // 2.判断笔记是否存在
        Note note = getById(id);
        if (note == null || note.getIsPrivate() || note.getHidden()) {
            throw new BadRequestException("笔记不存在");
        }
        // 2.1.★ 先把"原笔记"的归属信息取出来：下面会就地把这份 note 改成"采集者的副本"
        //     （setUserId / setId(null)），改完就再也拿不到原作者与所属课程了 ——
        //     通知要发给原作者、跳转要落到原笔记所在的小节，都依赖这三个值。
        Long originAuthorId = note.getUserId();
        Long originCourseId = note.getCourseId();
        Long originSectionId = note.getSectionId();

        // 3.另存一份
        note.setGatheredNoteId(note.getId());
        note.setIsGathered(true);
        note.setIsPrivate(true);
        note.setUserId(userId);
        note.setId(null);
        save(note);
        // 4.发送mq消息
        mqHelper.send(MqConstants.Binding.NOTE_GATHERED_OUT, userId);
        // 5.★ 站内通知（best-effort）：通知原笔记作者"有人采集了你的笔记"
        notifyGatheredOwner(originAuthorId, userId, originCourseId, originSectionId);
    }

    /**
     * 通知原笔记作者"有人采集了你的笔记"（best-effort）。
     *
     * <p><b>为什么整段 try/catch 且只打 warn</b>：采集是主流程，通知是附加价值。
     * 跨服务失败不该让"采集"报错 —— 与 tj-remark 的点赞通知同一套约定。</p>
     *
     * <p><b>为什么跳转落到"学习页 + 小节"而不是笔记本身</b>：笔记没有独立的前端路由，
     * {@code /learning?id=} 读的是<b>课程 id</b>，拿笔记 id 去跳必然落错页；
     * 而只给课程 id 会落到学习页的默认位置（用户最近看的那一节）。
     * 所以主 id 给课程、小节 id 走 {@code bizExt}，直接定位到那条笔记所在的位置。</p>
     *
     * <p>课程 id 取不到时<b>不给目标</b>（三个字段都为 null）：宁可只标记已读，也不要跳错页。</p>
     */
    private void notifyGatheredOwner(Long originAuthorId, Long gathererId, Long courseId, Long sectionId) {
        try {
            // 原笔记没有作者、或自己采集自己的笔记 → 不发
            if (originAuthorId == null || originAuthorId <= 0 || originAuthorId.equals(gathererId)) {
                return;
            }
            Long targetId = null;
            String targetType = null;
            String targetExt = null;
            if (courseId != null && courseId > 0) {
                targetId = courseId;
                targetType = InboxJumpType.LEARNING;
                targetExt = sectionId != null && sectionId > 0 ? String.valueOf(sectionId) : null;
            }
            final Long finalTargetId = targetId;
            final String finalTargetType = targetType;
            final String finalTargetExt = targetExt;
            runAfterCommit(() -> {
                try {
                    messageClient.createInboxNoticeAsync(
                            originAuthorId,
                            InboxNoticeType.NOTE,
                            "收到新的笔记采集",
                            "有人采集了你的笔记，点击查看",
                            finalTargetId,
                            finalTargetType,
                            finalTargetExt);
                } catch (Exception e) {
                    log.warn("投递采集站内通知失败（不影响采集本身）：originAuthorId={}, gathererId={}",
                            originAuthorId, gathererId, e);
                }
            });
        } catch (Exception e) {
            log.warn("投递采集站内通知失败（不影响采集本身）：originAuthorId={}, gathererId={}",
                    originAuthorId, gathererId, e);
        }
    }

    private static void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    @Override
    public void removeGatherNote(Long id) {
        // 1.笔记删除条件
        LambdaUpdateWrapper<Note> queryWrapper =
                Wrappers.lambdaUpdate(Note.class)
                        .eq(Note::getUserId, UserContext.getUser())
                        .eq(Note::getGatheredNoteId, id);
        // 2.删除笔记
        baseMapper.delete(queryWrapper);
    }

    @Override
    public void updateNote(NoteFormDTO noteDTO) {
        // 1.查询用户
        Long userId = UserContext.getUser();
        // 2.查询笔记
        Note note = getById(noteDTO.getId());
        // 不能为空
        AssertUtils.isNotNull(note, "笔记不存在");
        // 必须是自己的笔记或者自己采集的笔记
        AssertUtils.equals(note.getUserId(), userId, "笔记不存在");
        // 3.数据封装
        Note n = new Note();
        n.setId(noteDTO.getId());
        // 采集笔记不能设置公开
        if (noteDTO.getIsPrivate() != null) {
            n.setIsPrivate(note.getIsGathered() || noteDTO.getIsPrivate());
        }
        n.setContent(noteDTO.getContent());
        updateById(n);
    }

    @Override
    @SuppressWarnings("all")
    public PageDTO<NoteVO> queryNotePage(NotePageQuery query) {
        // 1.条件判断
        Long courseId = query.getCourseId();
        Long sectionId = query.getSectionId();
        if (courseId == null && sectionId == null) {
            throw new BadRequestException("课程或小节不能为空");
        }
        // 2.分页条件
        Page<Note> p = new Page<>(query.getPageNo(), query.getPageSize());
        // 3.获取用户
        Long userId = UserContext.getUser();
        // 4.搜索
        Page<Note> page = query.getOnlyMine() ?
                lambdaQuery()
                        .eq(Note::getUserId, userId)
                        .eq(Note::getHidden, false)
                        .eq(courseId != null, Note::getCourseId, courseId)
                        .eq(sectionId != null, Note::getSectionId, sectionId)
                        .orderByAsc(sectionId != null, Note::getNoteMoment)
                        .orderByDesc(sectionId == null, Note::getId)
                        .page(p)
                : baseMapper.queryNotePageBySectionId(p, userId, courseId, sectionId);
        // 5.数据处理
        return parseNotePages(page);
    }

    @Override
    public PageDTO<NoteAdminVO> queryNotePageForAdmin(NoteAdminPageQuery query) {
        // 1.分页条件
        Page<Note> notePage = new Page<>(query.getPageNo(), query.getPageSize());
        // 2.课程名称
        List<Long> courseIdList = null;
        if(StringUtils.isNotEmpty(query.getName())){
            // 2.1.查询课程信息
            courseIdList = searchClient.queryCoursesIdByName(query.getName());
            // 2.2.判空
            if(CollUtils.isEmpty(courseIdList)){
                return PageDTO.empty(notePage);
            }

        }
        // 3.排序条件
        if (StringUtils.isNotBlank(query.getSortBy())) {
            // query.getIsAsc() 需要判空，防止拆箱 NPE
            boolean asc = Boolean.TRUE.equals(query.getIsAsc());
            notePage.addOrder(asc
                    ? OrderItem.asc(query.getSortBy())
                    : OrderItem.desc(query.getSortBy()));
        } else {
            notePage.addOrder(OrderItem.desc(Constant.DATA_FIELD_NAME_CREATE_TIME));
        }

        // 4.搜索条件
        LocalDateTime beginTime = query.getBeginTime();
        LocalDateTime endTime = query.getEndTime();
        QueryWrapper<Note> wrapper = new QueryWrapper<>();
        wrapper.lambda()
                .in(CollUtils.isNotEmpty(courseIdList), Note::getCourseId, courseIdList)
                .eq(query.getHidden() != null, Note::getHidden, query.getHidden())
                .ge(beginTime != null, Note::getCreateTime, beginTime)
                .le(endTime != null, Note::getCreateTime, endTime);
        // 5.查询
        Page<Note> page = baseMapper.selectPage(notePage, wrapper);
        List<Note> records = page.getRecords();
        if (CollUtils.isEmpty(records)) {
            return PageDTO.empty(page);
        }
        // 6.数据处理
        List<NoteAdminVO> list = new ArrayList<>(records.size());
        // 6.1.获取笔记关联的id信息
        Set<Long> courseIds = new HashSet<>();
        Set<Long> csIds = new HashSet<>();
        Set<Long> uIds = new HashSet<>();
        Set<Long> noteIds = new HashSet<>();
        for (Note r : records) {
            if (r.getCourseId() != null) courseIds.add(r.getCourseId());
            if (r.getChapterId() != null) csIds.add(r.getChapterId());
            if (r.getSectionId() != null) csIds.add(r.getSectionId());
            if (r.getUserId() != null) uIds.add(r.getUserId());
            if (r.getId() != null) noteIds.add(r.getId());
        }
        // 6.2.并行扇出 4 路跨服务 RPC（课程、章节、用户、点赞数）
        CompletableFuture<List<CourseSimpleInfoDTO>> courseFuture = CollUtils.isEmpty(courseIds)
                ? CompletableFuture.completedFuture(Collections.emptyList())
                : AsyncTasks.supplyAsync(() -> courseClient.getSimpleInfoList(new ArrayList<>(courseIds)), virtualThreadExecutor);
        CompletableFuture<List<CataSimpleInfoDTO>> cataFuture = CollUtils.isEmpty(csIds)
                ? CompletableFuture.completedFuture(Collections.emptyList())
                : AsyncTasks.supplyAsync(() -> courseClient.batchQueryCatalogue(new ArrayList<>(csIds)), virtualThreadExecutor);
        CompletableFuture<List<UserDTO>> userFuture = CollUtils.isEmpty(uIds)
                ? CompletableFuture.completedFuture(Collections.emptyList())
                : AsyncTasks.supplyAsync(() -> userClient.queryUserByIds(uIds), virtualThreadExecutor);
        CompletableFuture<Map<Long, Integer>> likedFuture = CollUtils.isEmpty(noteIds)
                ? CompletableFuture.completedFuture(Collections.emptyMap())
                : AsyncTasks.supplyAsync(() -> remarkClient.getLikedTimes(noteIds, LikeBizType.NOTE), virtualThreadExecutor);

        // 6.3.本地 DB 统计每条笔记的被采集（引用）次数，留在当前线程与 4 路 RPC 重叠执行
        Map<Long, Integer> usedTimesMap = countGatheredTimes(noteIds);

        // 6.4.汇合 4 个 Future
        AsyncTasks.awaitAll(courseFuture, cataFuture, userFuture, likedFuture);
        List<CourseSimpleInfoDTO> courseInfos = AsyncTasks.await(courseFuture);
        Map<Long, String> courseMap = CollUtils.isEmpty(courseInfos) ?
                new HashMap<>() :
                courseInfos.stream().collect(Collectors.toMap(CourseSimpleInfoDTO::getId, CourseSimpleInfoDTO::getName));
        List<CataSimpleInfoDTO> csInfos = AsyncTasks.await(cataFuture);
        Map<Long, String> csNameMap = CollUtils.isEmpty(csInfos) ?
                new HashMap<>() :
                csInfos.stream().collect(Collectors.toMap(CataSimpleInfoDTO::getId, CataSimpleInfoDTO::getName));
        List<UserDTO> userInfos = AsyncTasks.await(userFuture);
        Map<Long, String> userMap = CollUtils.isEmpty(userInfos) ?
                new HashMap<>() :
                userInfos.stream().collect(Collectors.toMap(UserDTO::getId, UserDTO::getName));
        Map<Long, Integer> likedTimesMap = AsyncTasks.await(likedFuture);
        for (Note r : records) {
            NoteAdminVO v = BeanUtils.toBean(r, NoteAdminVO.class);
            v.setAuthorName(userMap.get(r.getUserId()));
            v.setCourseName(courseMap.get(r.getCourseId()));
            v.setChapterName(csNameMap.get(r.getChapterId()));
            v.setSectionName(csNameMap.get(r.getSectionId()));
            v.setUsedTimes(usedTimesMap.getOrDefault(r.getId(), 0));
            v.setLikedTimes(likedTimesMap != null ? likedTimesMap.getOrDefault(r.getId(), 0) : 0);
            list.add(v);
        }
        return new PageDTO<>(page.getTotal(), page.getPages(), list);
    }

    /**
     * 批量统计笔记被采集次数（按 gathered_note_id 分组聚合）。
     */
    private Map<Long, Integer> countGatheredTimes(Set<Long> noteIds) {
        if (CollUtils.isEmpty(noteIds)) {
            return Collections.emptyMap();
        }
        QueryWrapper<Note> gatherWrapper = new QueryWrapper<>();
        gatherWrapper.select("gathered_note_id AS noteId", "COUNT(*) AS cnt")
                .in("gathered_note_id", noteIds)
                .groupBy("gathered_note_id");
        List<Map<String, Object>> rows = baseMapper.selectMaps(gatherWrapper);
        if (CollUtils.isEmpty(rows)) {
            return Collections.emptyMap();
        }
        Map<Long, Integer> result = new HashMap<>(rows.size());
        for (Map<String, Object> row : rows) {
            if (row == null) continue;
            Object idVal = row.get("noteId");
            if (idVal == null) idVal = row.get("noteid");
            Object cntVal = row.get("cnt");
            if (idVal instanceof Number idNum && cntVal instanceof Number cntNum) {
                result.put(idNum.longValue(), cntNum.intValue());
            }
        }
        return result;
    }

    @Override
    public NoteAdminDetailVO queryNoteDetailForAdmin(Long id) {
        // 1.查询笔记
        Note note = getById(id);
        AssertUtils.isNotNull(note, "笔记不存在");
        // 2.转换VO
        NoteAdminDetailVO vo = BeanUtils.toBean(note, NoteAdminDetailVO.class);
        // 3.查询课程信息
        CourseFullInfoDTO courseInfo =
                courseClient.getCourseInfoById(note.getCourseId(), false, false);
        if (courseInfo != null) {
            // 3.1.课程信息
            vo.setCourseName(courseInfo.getName());
            // 3.2.课程分类信息
            List<Long> cateIds = List.of(
                    courseInfo.getFirstCateId(),
                    courseInfo.getSecondCateId(),
                    courseInfo.getThirdCateId());
            String categoryNames = categoryCache.getCategoryNames(cateIds);
            vo.setCategoryNames(categoryNames);
        }
        // 4.查询章节信息
        List<CataSimpleInfoDTO> cataInfos = courseClient
                .batchQueryCatalogue(List.of(note.getChapterId(), note.getSectionId()));
        if (cataInfos != null && cataInfos.size() == 2) {
            for (CataSimpleInfoDTO cataInfo : cataInfos) {
                if (cataInfo.getId().equals(note.getChapterId())) {
                    vo.setChapterName(cataInfo.getName());
                } else {
                    vo.setSectionName(cataInfo.getName());
                }
            }
        }
        // 5.查询用户信息
        // 5.1.查询采集过当前笔记的用户
        Set<Long> gatherUserIds = baseMapper.queryNoteGathers(id);
        Set<Long> uIds = gatherUserIds == null ? new HashSet<>() : new HashSet<>(gatherUserIds);
        vo.setUsedTimes(uIds.size());
        // 5.2.当前笔记作者
        Long authorId = note.getAuthorId();
        uIds.add(authorId);
        // 5.3.查询用户
        uIds.remove(0L);
        List<UserDTO> users = userClient.queryUserByIds(uIds);
        if (users != null && users.size() == uIds.size()) {
            uIds.remove(authorId);
            // 填充作者信息
            users.stream().filter(u -> u.getId().equals(authorId)).findAny().ifPresent(u -> {
                vo.setAuthorName(u.getName());
                vo.setAuthorPhone(u.getCellPhone());
            });
            // 填充采集者信息
            List<String> gathers = users.stream()
                    .filter(u -> !u.getId().equals(authorId))
                    .map(UserDTO::getName).collect(Collectors.toList());
            vo.setGathers(gathers);
        }
        return vo;
    }

    @Override
    public void hiddenNote(Long id, boolean hidden) {
        Note note = new Note();
        note.setId(id);
        note.setHidden(hidden);
        updateById(note);
    }

    @Override
    public void removeMyNote(Long id) {
        // 1.获取用户
        Long userId = UserContext.getUser();
        // 2.查询笔记
        Note note = getById(id);
        // 3.必须是自己的笔记才能删除
        AssertUtils.equals(userId, note.getUserId(), "无权删除他人笔记");
        // 4.删除笔记
        removeById(id);
    }

    /**
     * 把分页查出的笔记实体补齐为 VO（作者信息 + 点赞状态 + 点赞数）。
     *
     * <p>用户端分页除了点赞总数还会查"当前登录用户是否点赞"（{@code isBizLiked}）；
     * 管理端分页只需展示聚合指标，因此只查 {@code getLikedTimes}、不查个人点赞态。</p>
     */
    private PageDTO<NoteVO> parseNotePages(Page<Note> page) {
        // 1.非空判断
        List<Note> records = page.getRecords();
        if (CollUtils.isEmpty(records)) {
            return PageDTO.empty(page);
        }
        // 2.收集作者id与笔记id，并行扇出 3 路跨服务 RPC（作者信息、点赞状态、点赞数）
        //   ★ 必须带上 bizType=NOTE：remark 侧的点赞集合是按类型隔离的
        //   （likes:set:biz:type:{bizType}:{bizId}，点赞态与点赞数 SCARD 都查它），
        //   且 AsyncTasks 会自动透传 UserContext，保证 UserRelayClientInterceptor 能向 remark 透传当前用户身份。
        Set<Long> userIds = records.stream()
                .map(Note::getAuthorId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> noteIds = records.stream()
                .map(Note::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        CompletableFuture<List<UserDTO>> userFuture = CollUtils.isEmpty(userIds)
                ? CompletableFuture.completedFuture(Collections.emptyList())
                : AsyncTasks.supplyAsync(() -> userClient.queryUserByIds(userIds), virtualThreadExecutor);
        CompletableFuture<Set<Long>> likedFuture = CollUtils.isEmpty(noteIds)
                ? CompletableFuture.completedFuture(Collections.emptySet())
                : AsyncTasks.supplyAsync(() -> remarkClient.isBizLiked(noteIds, LikeBizType.NOTE), virtualThreadExecutor);
        CompletableFuture<Map<Long, Integer>> likedTimesFuture = CollUtils.isEmpty(noteIds)
                ? CompletableFuture.completedFuture(Collections.emptyMap())
                : AsyncTasks.supplyAsync(() -> remarkClient.getLikedTimes(noteIds, LikeBizType.NOTE), virtualThreadExecutor);

        AsyncTasks.awaitAll(userFuture, likedFuture, likedTimesFuture);
        List<UserDTO> stuInfos = AsyncTasks.await(userFuture);
        Map<Long, UserDTO> sMap = CollUtils.isEmpty(stuInfos) ?
                new HashMap<>() :
                stuInfos.stream().collect(Collectors.toMap(UserDTO::getId, s -> s));
        Set<Long> likedNoteIds = AsyncTasks.await(likedFuture);
        if (likedNoteIds == null) {
            likedNoteIds = Collections.emptySet();
        }
        Map<Long, Integer> likedTimesMap = AsyncTasks.await(likedTimesFuture);
        if (likedTimesMap == null) {
            likedTimesMap = Collections.emptyMap();
        }

        // 4.处理VO
        List<NoteVO> list = new ArrayList<>(records.size());
        for (Note r : records) {
            NoteVO v = BeanUtils.toBean(r, NoteVO.class);
            UserDTO author = sMap.get(r.getAuthorId());
            if(author != null) {
                v.setAuthorId(author.getId());
                v.setAuthorName(author.getName());
                v.setAuthorIcon(author.getIcon());
            }
            v.setIsGathered(BooleanUtils.isTrue(r.getIsGathered()));
            // 4.1.点赞状态（未登录或 remark 降级时 likedNoteIds 为空集，结果就是"都没点赞"）
            v.setLiked(likedNoteIds.contains(r.getId()));
            // 4.2.点赞数：来自 remark 的 GetLikedTimes（Redis 实时值）。
            //     取不到的键按 0 填 —— 前端 Note.vue 虽然写了 `?? 0`，但出参统一非 null
            //     是更稳妥的约定（不让前端为每个渲染点各自兜底），
            //     "从未被赞过"与"remark 不可用"在这里都是 0，与 ReplyVO#likedTimes 的口径一致。
            //     注意：note 表本身**没有** liked_times 列，这个值不落库、每次查询现取，
            //     因此不存在"MQ 回写滞后"的问题（与回答列表改造前的做法不同）。
            v.setLikedTimes(likedTimesMap.getOrDefault(r.getId(), 0));
            list.add(v);
        }
        return new PageDTO<>(page.getTotal(), page.getPages(), list);
    }
}

