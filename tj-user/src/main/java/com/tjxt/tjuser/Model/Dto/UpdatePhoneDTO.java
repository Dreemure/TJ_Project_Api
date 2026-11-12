package com.tjxt.tjuser.Model.Dto;

import com.tjxt.tjcommon.Constants.RegexConstants;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/**
 * 当前用户更换绑定手机号的表单，独立于修改密码操作。
 * <p>目前仅校验格式与占用，尚未校验短信验证码；接通短信后需增加 code 并在服务层验证。
 */
@Data
@Schema(description = "修改绑定手机号的表单实体")
public class UpdatePhoneDTO {

    @Schema(description = "新的手机号", example = "13800010004")
    @NotBlank(message = "手机号不能为空")
    // 复用 tj-common 的 PHONE_PATTERN（编译期常量，可用于注解），不要在这里另写一份正则
    @Pattern(regexp = RegexConstants.PHONE_PATTERN, message = "手机号格式不正确")
    private String cellPhone;
}
