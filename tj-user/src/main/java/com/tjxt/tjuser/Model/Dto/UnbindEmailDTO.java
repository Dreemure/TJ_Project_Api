package com.tjxt.tjuser.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 当前登录用户解绑邮箱的表单（可选请求体）。
 * <p>提供 {@code password} 时服务端会强制校验当前账号密码，防止登录态被盗后直接解绑；
 * 学习项目允许不传请求体以兼容无 body 的 DELETE 调用，生产环境建议必传密码或邮箱/短信验证码。</p>
 */
@Data
@Schema(description = "解绑邮箱的表单实体（可选）")
public class UnbindEmailDTO {

    @Schema(description = "当前登录密码（传入时做二次身份校验；不传则跳过）", example = "123321")
    private String password;
}
