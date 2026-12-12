package com.tjxt.messageservice.Controller;

import com.tjxt.messageservice.Model.Dto.NoticeTemplateDTO;
import com.tjxt.messageservice.Model.Dto.NoticeTemplateFormDTO;
import com.tjxt.messageservice.Model.Query.NoticeTemplatePageQuery;
import com.tjxt.messageservice.Service.INoticeTemplateService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * <p>
 * 通知模板 前端控制器
 * </p>
 */
@RestController
@RequestMapping("/v2/notice-templates")
@Tag(name = "通知模板管理接口")
@RequiredArgsConstructor
public class NoticeTemplateController {

    private final INoticeTemplateService noticeTemplateService;

    /**
     * 新增通知模板。
     *
     * @param noticeTemplateFormDTO 调用方传入的通知模板表单数据
     * @return 查询得到或新生成的标识
     */
    @PreAuthorize("hasAuthority('message:manage')") // 原：@PreAuthorize("hasRole('STAFF')")
    @PostMapping
    @Operation(summary = "新增通知模板")
    public Long saveNoticeTemplate(@RequestBody NoticeTemplateFormDTO noticeTemplateFormDTO){
        return noticeTemplateService.saveNoticeTemplate(noticeTemplateFormDTO);
    }

    /**
     * 更新通知模板。
     *
     * @param noticeTemplateFormDTO 调用方传入的通知模板表单数据
     * @param id 模板id
     */
    @PreAuthorize("hasAuthority('message:manage')") // 原：@PreAuthorize("hasRole('STAFF')")
    @PutMapping("/{id}")
    @Operation(summary = "更新通知模板")
    public void updateNoticeTemplate(
            @RequestBody NoticeTemplateFormDTO noticeTemplateFormDTO,
            @Parameter(description = "模板id", example = "1") @PathVariable("id") Long id){
        noticeTemplateFormDTO.setId(id);
        noticeTemplateService.updateNoticeTemplate(noticeTemplateFormDTO);
    }

    /**
     * 分页查询通知模板。
     *
     * @param pageQuery 分页和筛选条件
     * @return 通知模板的分页结果
     */
    @GetMapping
    @Operation(summary = "分页查询通知模板")
    public PageDTO<NoticeTemplateDTO> queryNoticeTemplates(NoticeTemplatePageQuery pageQuery){
        return noticeTemplateService.queryNoticeTemplates(pageQuery);
    }

    /**
     * 根据id查询模板。
     *
     * @param id 模板id
     * @return 通知模板
     */
    @GetMapping("/{id}")
    @Operation(summary = "根据id查询模板")
    public NoticeTemplateDTO queryNoticeTemplate(@Parameter(description = "模板id", example = "1") @PathVariable("id") Long id){
        return noticeTemplateService.queryNoticeTemplate(id);
    }
}

