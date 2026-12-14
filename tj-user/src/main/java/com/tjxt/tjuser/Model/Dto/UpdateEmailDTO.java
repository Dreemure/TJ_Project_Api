package com.tjxt.tjuser.Model.Dto;

import com.tjxt.tjcommon.Constants.RegexConstants;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 当前登录用户绑定或修改邮箱的表单。
 * <p>学习项目当前仅校验邮箱格式；生产环境应增加 SMTP 邮箱验证码或确认链接校验，确认邮箱归属后再落库。</p>
 */
@Data
@Schema(description = "绑定或修改邮箱的表单实体")
public class UpdateEmailDTO {

    @Schema(description = "新的邮箱地址", example = "student@example.com")
    @NotBlank(message = "邮箱不能为空")
    @Size(max = 128, message = "邮箱长度不能超过 128 个字符")
    @Pattern(regexp = RegexConstants.EMAIL_PATTERN, message = "邮箱格式不正确")
    private String email;
}
