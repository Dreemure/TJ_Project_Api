package com.tjxt.tjlearning.Service.Impl;

import com.tjxt.tjlearning.Entity.InteractionQuestion;
import com.tjxt.tjlearning.Entity.InteractionReply;
import com.tjxt.tjlearning.Entity.Note;
import com.tjxt.tjlearning.Mapper.InteractionQuestionMapper;
import com.tjxt.tjlearning.Mapper.InteractionReplyMapper;
import com.tjxt.tjlearning.Mapper.NoteMapper;
import com.tjxt.tjlearning.Service.IBizOwnerService;
import com.tjxt.tjmicroservice.Constants.LikeBizType;
import com.tjxt.tjmicroservice.Model.Dto.Learning.BizOwnerDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * <p>
 * 业务对象作者查询 服务实现类
 * </p>
 *
 * <p><b>为什么直接注入三个 Mapper，而不是注入 {@code INoteService} 等三个服务</b>：
 * 这里只做一次 {@code selectById} 的主键查询，走服务层不会多出任何校验或过滤逻辑，
 * 却会把三个服务的全部依赖（它们各自还注入着 gRPC 客户端、缓存、MQ 助手）拖进本类的
 * Bean 图里，徒增启动期依赖与将来产生循环依赖的风险。查询本身是只读的，用最窄的依赖即可。</p>
 *
 * @author 虎哥
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BizOwnerServiceImpl implements IBizOwnerService {

    /**
     * "没有作者"的约定返回值（与 {@code GetBizOwnerResponse} 的契约一致：查不到返回 0）。
     */
    private static final Long NO_OWNER = 0L;

    /**
     * "没有课程归属 / 不知道落在哪个课程"的约定返回值（proto 的 {@code courseId=0}）。
     * QA 恒为它（回答与提问都不挂在课程下）；NOTE 查不到内容时也是它。
     */
    private static final Long NO_COURSE = 0L;

    private final NoteMapper noteMapper;

    private final InteractionReplyMapper replyMapper;

    private final InteractionQuestionMapper questionMapper;

    @Override
    public BizOwnerDTO getBizOwner(Long bizId, String bizType) {
        // 1.参数校验：两者都是定位数据所必需的，缺一个就无法查（bizId<=0 在自增/雪花id里都不可能是合法值）
        //   这里返回 0 而不是抛异常，理由见接口注释：调用方对"没有作者"的处理就是跳过通知。
        if (bizId == null || bizId <= 0) {
            log.warn("查询业务对象作者缺少 bizId，已返回 userId=0/courseId=0：bizId={}, bizType={}", bizId, bizType);
            return noOwner();
        }
        // 2.bizType 必传：NOTE 与 QA 查的是两张不同的表，没有类型就不知道该查哪张
        //   （也不能"两张都查一遍再合并"：QA 与 NOTE 的 id 由各自业务发号，同号是常态，
        //    合并的结果会把别人的笔记作者当成回答作者，通知就发错人了）。
        if (bizType == null || bizType.isBlank()) {
            log.warn("查询业务对象作者缺少 bizType（bizType 必传），已返回 userId=0/courseId=0：bizId={}", bizId);
            return noOwner();
        }
        // 3.按业务类型分流。取值用 SDK 的 LikeBizType 常量，不写字面量：
        //   它与前端 LIKE_BIZ_TYPE、remark 的点赞集合 key 是同一个契约值，三处漂移的表现是"静默查不到"。
        if (LikeBizType.NOTE.equals(bizType)) {
            // 笔记的作者列就是 note.user_id（note.author_id 是"采集/转载"语义的作者，两者在同一行时取值相同）
            Note note = noteMapper.selectById(bizId);
            if (note == null) {
                return noOwner();
            }
            // ★ 笔记要连 course_id 一起带回去：笔记没有独立的前端路由（/learning?id= 读的是课程 id），
            //   "笔记被赞"的通知只能落到它所属的课程页，而 course_id 只有 note 这一行有。
            //   与 userId 同一次 selectById 取出来，不额外查库；列值为 null 时折成 0（=不知道落点），
            //   由调用方决定"不设置跳转目标"，而不是拿一个 null/0 去跳错页。
            return new BizOwnerDTO(orNoOwner(note.getUserId()), orNoCourse(note.getCourseId()),
                    orNoCourse(note.getSectionId()));
        }
        if (LikeBizType.QA.equals(bizType)) {
            // QA 这一种 bizType 同时覆盖"回答/评论"和"提问"两类对象（前端点赞时只传 QA + 被赞对象的id），
            // 所以先查 interaction_reply，查不到再退到 interaction_question —— 两张表都有 user_id 列。
            // 顺序不能反：点赞绝大多数发生在回答/评论上，先查 reply 命中率更高；
            // 代价是同号 id 会优先取 reply 的作者，这是 QA 单一 bizType 本身带来的固有歧义
            // （改掉它要给前端新增 bizType 取值，不在本次范围内）。
            // courseId 一律 0：回答/提问没有课程归属（它们挂在问题/课程讨论下，前端 /ask/askDetails
            // 用的是问题id，不需要课程），调用方据此按原样用 (bizId, "QA") 作跳转目标。
            InteractionReply reply = replyMapper.selectById(bizId);
            if (reply != null && reply.getUserId() != null) {
                return new BizOwnerDTO(reply.getUserId(), NO_COURSE);
            }
            InteractionQuestion question = questionMapper.selectById(bizId);
            if (question != null && question.getUserId() != null) {
                return new BizOwnerDTO(question.getUserId(), NO_COURSE);
            }
            return noOwner();
        }
        // 4.其余类型（如只用于收藏的 COURSE）没有"内容作者"这个概念：返回 0 让调用方跳过通知，
        //   同时打一条 warn —— 这不是错误，但通常意味着上游传了一个本不该传的类型，日志要看得见。
        log.warn("查询业务对象作者时遇到不支持的类型，已返回 userId=0/courseId=0：bizId={}, bizType={}", bizId, bizType);
        return noOwner();
    }

    /**
     * "没有作者/没有课程"的统一构造（userId=0, courseId=0）。
     * 集中一处构造：将来契约再加字段时，只改这里，不会漏掉某个返回分支而返回 null。
     */
    private static BizOwnerDTO noOwner() {
        return new BizOwnerDTO(NO_OWNER, NO_COURSE);
    }

    /**
     * 列值为 null 时统一折成 0（作者列理论上非空，但历史数据/脏数据不该让调用方拿到 null 去写通知）。
     */
    private Long orNoOwner(Long userId) {
        return userId == null ? NO_OWNER : userId;
    }

    /**
     * 课程列值为 null 时统一折成 0（=不知道笔记属于哪个课程，调用方据此不设置跳转目标）。
     */
    private Long orNoCourse(Long courseId) {
        return courseId == null ? NO_COURSE : courseId;
    }
}
