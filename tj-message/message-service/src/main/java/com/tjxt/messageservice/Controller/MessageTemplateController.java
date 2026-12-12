package com.tjxt.messageservice.Controller;

import com.tjxt.messageservice.Model.Dto.MessageTemplateDTO;
import com.tjxt.messageservice.Model.Dto.MessageTemplateFormDTO;
import com.tjxt.messageservice.Model.Query.MessageTemplatePageQuery;
import com.tjxt.messageservice.Service.IMessageTemplateService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * <p>
 * 第三方短信平台模板信息管理 前端控制器
 * </p>
 */
@Tag(name = "短信模板管理接口")
@RestController
@RequestMapping("/v2/message-templates")
@RequiredArgsConstructor
public class MessageTemplateController {

    private final IMessageTemplateService messageTemplateService;

    /**
     * 新增短信模板。
     *
     * @param messageTemplateDTO 调用方传入的消息模板表单数据
     * @return 查询得到或新生成的标识
     */
    @PreAuthorize("hasAuthority('message:manage')") // 原：@PreAuthorize("hasRole('STAFF')")
    @PostMapping
    @Operation(summary = "新增短信模板")
    public Long saveMessageTemplate(@RequestBody MessageTemplateFormDTO messageTemplateDTO){
        return messageTemplateService.saveMessageTemplate(messageTemplateDTO);
    }

    /**
     * 更新短信模板。
     *
     * @param messageTemplateDTO 调用方传入的消息模板表单数据
     * @param id 短信模板id
     */
    @PreAuthorize("hasAuthority('message:manage')") // 原：@PreAuthorize("hasRole('STAFF')")
    @PutMapping("/{id}")
    @Operation(summary = "更新短信模板")
    public void updateMessageTemplate(
            @RequestBody MessageTemplateFormDTO messageTemplateDTO,
            @Parameter(description = "短信模板id", example = "1") @PathVariable("id") Long id){
        messageTemplateDTO.setId(id);
        messageTemplateService.updateMessageTemplate(messageTemplateDTO);
    }

    /**
     * 分页查询短信模板。
     *
     * @param pageQuery 分页和筛选条件
     * @return 消息模板的分页结果
     */
    @GetMapping
    @Operation(summary = "分页查询短信模板")
    public PageDTO<MessageTemplateDTO> queryMessageTemplates(MessageTemplatePageQuery pageQuery){
        return messageTemplateService.queryMessageTemplates(pageQuery);
    }

    /**
     * 根据id查询短信模板。
     *
     * @param id 模板id
     * @return 消息模板
     */
    @GetMapping("/{id}")
    @Operation(summary = "根据id查询短信模板")
    public MessageTemplateDTO queryMessageTemplate(@Parameter(description = "模板id", example = "1") @PathVariable("id") Long id){
        return messageTemplateService.queryMessageTemplate(id);
    }
}

