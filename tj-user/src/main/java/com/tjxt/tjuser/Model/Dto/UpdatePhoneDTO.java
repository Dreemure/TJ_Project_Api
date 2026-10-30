package com.tjxt.tjuser.Model.Dto;

import com.tjxt.tjcommon.Constants.RegexConstants;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/**
 * 修改「当前登录用户」绑定手机号的表单。
 *
 * <p><b>为什么单独一个 DTO 而不是复用 {@code UserFormDTO}</b>：后者的契约是
 * {@code updateUserWithPassword}（昵称/头像/性别 + <b>必须同时改密</b>，
 * {@code oldPassword} 与 {@code password} 都是 {@code @NotNull}）。
 * 换手机号跟改密码是两件互不相干的事，硬塞进那个表单会让用户"只想换手机号却被迫改密码"。</p>
 *
 * <p><b>★ 当前没有短信验证</b>：真实的换绑流程应当是「新手机号 + 短信验证码」两步
 * （先 {@code POST /v2/users/verify-code} 发码，再带着 {@code code} 提交）。
 * 本项目的短信通道未接通（需要第三方平台账号），所以这里<b>只做格式与占用校验</b>，
 * 不校验验证码 —— 这是<b>已知的安全缺口</b>，接入短信后应在
 * {@code IUserService#updateCurrentUserPhone} 里补上 {@code codeService.checkCode}，
 * 并在本类加一个 {@code code} 字段（与 {@code StudentFormDTO} 的写法一致）。</p>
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
