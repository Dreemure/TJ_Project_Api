package com.tjxt.messageservice.Controller;

import com.tjxt.messageservice.Model.Dto.NoticeTaskDTO;
import com.tjxt.messageservice.Model.Dto.NoticeTaskFormDTO;
import com.tjxt.messageservice.Model.Query.NoticeTaskPageQuery;
import com.tjxt.messageservice.Service.INoticeTaskService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * <p>
 * 系统通告的任务表，可以延期或定期发送通告 前端控制器
 * </p>
 */
@Tag(name = "短信任务管理接口")
@RestController
@RequestMapping("/v2/notice-tasks")
@RequiredArgsConstructor
public class NoticeTaskController {

    private final INoticeTaskService noticeTaskService;

    /**
     * 新增通知任务。
     *
     * @param noticeTaskFormDTO 调用方传入的通知任务表单数据
     * @return 查询得到或新生成的标识
     */
    @PreAuthorize("hasAuthority('message:manage')") // 原：@PreAuthorize("hasRole('STAFF')")
    @PostMapping
    @Operation(summary = "新增通知任务")
    public Long saveNoticeTask(@RequestBody NoticeTaskFormDTO noticeTaskFormDTO){
        return noticeTaskService.saveNoticeTask(noticeTaskFormDTO);
    }

    /**
     * 更新通知任务。
     *
     * @param noticeTaskFormDTO 调用方传入的通知任务表单数据
     * @param id 任务id
     */
    @PreAuthorize("hasAuthority('message:manage')") // 原：@PreAuthorize("hasRole('STAFF')")
    @PutMapping("/{id}")
    @Operation(summary = "更新通知任务")
    public void updateNoticeTask(
            @RequestBody NoticeTaskFormDTO noticeTaskFormDTO,
            @Parameter(description = "任务id", example = "1") @PathVariable("id") Long id){
        noticeTaskFormDTO.setId(id);
        noticeTaskService.updateNoticeTask(noticeTaskFormDTO);
    }

    /**
     * 查询通知任务。
     *
     * @param pageQuery 分页和筛选条件
     * @return 通知任务的分页结果
     */
    @GetMapping
    @Operation(description = "分页查询通知任务")
    public PageDTO<NoticeTaskDTO> queryNoticeTasks(NoticeTaskPageQuery pageQuery){
        return noticeTaskService.queryNoticeTasks(pageQuery);
    }

    /**
     * 根据id查询任务。
     *
     * @param id 任务id
     * @return 通知任务
     */
    @GetMapping("/{id}")
    @Operation(summary = "根据id查询任务")
    public NoticeTaskDTO queryNoticeTask(@Parameter(description = "任务id", example = "1") @PathVariable("id") Long id){
        return noticeTaskService.queryNoticeTask(id);
    }
}

