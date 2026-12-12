package com.tjxt.messageservice.Controller;

import com.tjxt.messageservice.Model.Dto.SmsThirdPlatformDTO;
import com.tjxt.messageservice.Model.Dto.SmsThirdPlatformFormDTO;
import com.tjxt.messageservice.Model.Query.SmsThirdPlatformPageQuery;
import com.tjxt.messageservice.Service.ISmsThirdPlatformService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * <p>
 * 第三方云通讯平台 前端控制器
 * </p>
 */
@Tag(name = "短信平台管理接口")
@RestController
@RequestMapping("/v2/sms-platforms")
@RequiredArgsConstructor
public class SmsThirdPlatformController {

    private final ISmsThirdPlatformService smsThirdPlatformService;

    /**
     * 新增短信平台信息。
     *
     * @param smsThirdPlatformDTO 调用方传入的短信第三方平台表单数据
     * @return 查询得到或新生成的标识
     */
    @PreAuthorize("hasAuthority('message:manage')") // 原：@PreAuthorize("hasRole('STAFF')")
    @PostMapping
    @Operation(summary = "新增短信平台信息")
    public Long saveSmsThirdPlatform(@RequestBody SmsThirdPlatformFormDTO smsThirdPlatformDTO){
        return smsThirdPlatformService.saveSmsThirdPlatform(smsThirdPlatformDTO);
    }

    /**
     * 更新短信平台信息。
     *
     * @param smsThirdPlatformDTO 调用方传入的短信第三方平台表单数据
     * @param id 短信平台id
     */
    @PreAuthorize("hasAuthority('message:manage')") // 原：@PreAuthorize("hasRole('STAFF')")
    @PutMapping("/{id}")
    @Operation(summary = "更新短信平台信息")
    public void updateSmsThirdPlatform(
            @RequestBody SmsThirdPlatformFormDTO smsThirdPlatformDTO,
            @Parameter(description = "短信平台id", example = "1") @PathVariable("id") Long id){
        smsThirdPlatformDTO.setId(id);
        smsThirdPlatformService.updateSmsThirdPlatform(smsThirdPlatformDTO);
    }

    /**
     * 分页查询短信平台信息。
     *
     * @param pageQuery 分页和筛选条件
     * @return 短信第三方平台的分页结果
     */
    @GetMapping
    @Operation(summary = "分页查询短信平台信息")
    public PageDTO<SmsThirdPlatformDTO> querySmsThirdPlatforms(SmsThirdPlatformPageQuery pageQuery){
        return smsThirdPlatformService.querySmsThirdPlatforms(pageQuery);
    }

    /**
     * 根据id查询短信平台信息。
     *
     * @param id 短信平台id
     * @return 短信第三方平台
     */
    @GetMapping("/{id}")
    @Operation(summary = "根据id查询短信平台信息")
    public SmsThirdPlatformDTO querySmsThirdPlatform(
            @Parameter(description = "短信平台id", example = "1") @PathVariable("id") Long id){
        return smsThirdPlatformService.querySmsThirdPlatform(id);
    }
}
