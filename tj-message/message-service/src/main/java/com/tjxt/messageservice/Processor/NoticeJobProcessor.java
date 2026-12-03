package com.tjxt.messageservice.Processor;

import com.tjxt.messageservice.Entity.NoticeTask;
import com.tjxt.messageservice.Service.INoticeTaskService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tech.powerjob.worker.core.processor.ProcessResult;
import tech.powerjob.worker.core.processor.TaskContext;
import tech.powerjob.worker.core.processor.sdk.MapProcessor;
import java.util.ArrayList;
import java.util.List;

/**
 * 执行通知任务任务。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NoticeJobProcessor implements MapProcessor {

    private final INoticeTaskService taskService;

    @Override
    public ProcessResult process(TaskContext context) throws Exception {
        // 1. 根任务：负责拆分数据、分发子任务
        if (isRootTask()) {
            String jobParam = context.getJobParams();
            int pageSize = StringUtils.isNumeric(jobParam) ? Integer.parseInt(jobParam) : 10;

            // 先查出总共有多少条待处理任务，决定要拆成几个子任务
            PageDTO<NoticeTask> firstPage = taskService.queryTodoNoticeTaskByPage(1, pageSize);
            if (firstPage.isEmpty()) {
                return new ProcessResult(true, "无待处理任务");
            }

            long total = firstPage.getTotal();
            long totalPages = (total + pageSize - 1) / pageSize;

            // 按“页码”拆分：每个子任务负责一页
            List<Integer> subTasks = new ArrayList<>();
            for (int i = 1; i <= totalPages; i++) {
                subTasks.add(i);
            }

            // 分发子任务，每个子任务携带一个页码
            map(subTasks, "PAGE_TASK");
            return new ProcessResult(true, "已分发 " + totalPages + " 个子任务");
        }

        // 2. 子任务：每个子任务处理自己那一页
        Integer pageIndex = (Integer) context.getSubTask();
        String jobParam = context.getJobParams();
        int pageSize = StringUtils.isNumeric(jobParam) ? Integer.parseInt(jobParam) : 10;

        PageDTO<NoticeTask> page = taskService.queryTodoNoticeTaskByPage(pageIndex, pageSize);
        if (page.isEmpty()) {
            return new ProcessResult(true, "第 " + pageIndex + " 页无数据");
        }

        for (NoticeTask noticeTask : page.getList()) {
            taskService.handleTask(noticeTask);
        }

        return new ProcessResult(true, "第 " + pageIndex + " 页处理完成，共 " + page.getList().size() + " 条");
    }
}