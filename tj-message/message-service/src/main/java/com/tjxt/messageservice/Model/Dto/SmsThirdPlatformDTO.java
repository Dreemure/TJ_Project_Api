package com.tjxt.messageservice.Model.Dto;

import com.tjxt.tjcommon.Model.Dto.BaseDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * <p>
 * 第三方云通讯平台
 * </p>
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Schema(description = "短信第三方平台信息")
public class SmsThirdPlatformDTO extends BaseDTO {

    @Schema(description = "短信平台id，新增时无需填写")
    private Long id;
    
    @Schema(description = "短信平台名称")
    private String name;
    
    @Schema(description = "短信平台代码，例如：ali")
    private String code;
    
    @Schema(description = "数字越小优先级越高，最小为0")
    private Integer priority;
    
    @Schema(description = "短信平台状态：0-禁用，1-启用")
    private Integer status;
}