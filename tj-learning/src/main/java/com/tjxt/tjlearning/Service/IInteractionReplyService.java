package com.tjxt.tjlearning.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjlearning.Entity.InteractionReply;
import com.tjxt.tjlearning.Model.Dto.ReplyDTO;
import com.tjxt.tjlearning.Model.Query.ReplyPageQuery;
import com.tjxt.tjlearning.Model.Vo.ReplyVO;

/**
 * <p>
 * 互动问题的回答或评论 服务类
 * </p>
 */
public interface IInteractionReplyService extends IService<InteractionReply> {

    /**
     * 保存回复。
     *
     * @param replyDTO 调用方传入的回复数据
     */
    void saveReply(ReplyDTO replyDTO);

    /**
     * 分页查询回复。
     *
     * @param pageQuery 分页和筛选条件
     * @param forAdmin 是否for管理端
     * @return 回复的分页结果
     */
    PageDTO<ReplyVO> queryReplyPage(ReplyPageQuery pageQuery, boolean forAdmin);

    /**
     * 修改指定课程回复的隐藏状态。
     *
     * @param id 课程回复 ID
     * @param hidden 是否隐藏
     */
    void hiddenReply(Long id, Boolean hidden);

    /**
     * 按指定 ID查询回复。
     *
     * @param id 课程回复 ID
     * @return 回复
     */
    ReplyVO queryReplyById(Long id);
}
