package com.tjxt.tjuser.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * <p>
 * 学生注册和修改密码的表单实体
 * </p>
 * <p>
 * 学员注册与「忘记密码 / 修改密码」共用一份表单：手机号 + 密码 + 短信验证码。
 * </p>
 */
@Data
@Schema(description = "学生注册和修改密码的表单实体")
public class StudentFormDTO {

    @Schema(description = "手机号", example = "13800010004")
    private String cellPhone;

    @Schema(description = "密码", example = "123456")
    private String password;

    @Schema(description = "验证码", example = "645632")
    private String code;
}
