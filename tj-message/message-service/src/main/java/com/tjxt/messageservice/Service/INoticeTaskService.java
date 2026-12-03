package com.tjxt.messageservice.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.messageservice.Entity.NoticeTask;
import com.tjxt.messageservice.Model.Dto.NoticeTaskDTO;
import com.tjxt.messageservice.Model.Dto.NoticeTaskFormDTO;
import com.tjxt.messageservice.Model.Query.NoticeTaskPageQuery;
import com.tjxt.tjcommon.Model.Dto.PageDTO;

/**
 * <p>
 * 系统通告的任务表，可以延期或定期发送通告 服务类
 * </p>
 */
public interface INoticeTaskService extends IService<NoticeTask> {

    /**
     * 保存通知任务。
     *
     * @param noticeTaskFormDTO 调用方传入的通知任务表单数据
     * @return 查询得到或新生成的标识
     */
    Long saveNoticeTask(NoticeTaskFormDTO noticeTaskFormDTO);

    /**
     * 处理任务。
     *
     * @param noticeTask 传入的通知任务
     */
    void handleTask(NoticeTask noticeTask);

    /**
     * 更新通知任务。
     *
     * @param noticeTaskFormDTO 调用方传入的通知任务表单数据
     */
    void updateNoticeTask(NoticeTaskFormDTO noticeTaskFormDTO);

    /**
     * 查询通知任务。
     *
     * @param pageQuery 分页和筛选条件
     * @return 通知任务的分页结果
     */
    PageDTO<NoticeTaskDTO> queryNoticeTasks(NoticeTaskPageQuery pageQuery);

    /**
     * 查询通知任务。
     *
     * @param id 通知任务 ID
     * @return 通知任务
     */
    NoticeTaskDTO queryNoticeTask(Long id);

    /**
     * 分页筛选需要执行的通知任务。
     *
     * @param pageNo 要查询的页码
     * @param size 待处理的条目数
     * @return 通知任务的分页结果
     */
    PageDTO<NoticeTask> queryTodoNoticeTaskByPage(int pageNo, int size);
}
