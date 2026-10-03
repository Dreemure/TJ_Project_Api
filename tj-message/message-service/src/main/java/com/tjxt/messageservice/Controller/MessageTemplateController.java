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

    @PostMapping
    @Operation(summary = "新增短信模板")
    public Long saveMessageTemplate(@RequestBody MessageTemplateFormDTO messageTemplateDTO){
        return messageTemplateService.saveMessageTemplate(messageTemplateDTO);
    }

    @PutMapping("/{id}")
    @Operation(summary = "更新短信模板")
    public void updateMessageTemplate(
            @RequestBody MessageTemplateFormDTO messageTemplateDTO,
            @Parameter(description = "短信模板id", example = "1") @PathVariable("id") Long id){
        messageTemplateDTO.setId(id);
        messageTemplateService.updateMessageTemplate(messageTemplateDTO);
    }

    @GetMapping
    @Operation(summary = "分页查询短信模板")
    public PageDTO<MessageTemplateDTO> queryMessageTemplates(MessageTemplatePageQuery pageQuery){
        return messageTemplateService.queryMessageTemplates(pageQuery);
    }

    @GetMapping("/{id}")
    @Operation(summary = "根据id查询短信模板")
    public MessageTemplateDTO queryMessageTemplate(@Parameter(description = "模板id", example = "1") @PathVariable("id") Long id){
        return messageTemplateService.queryMessageTemplate(id);
    }
}

