package com.tjxt.tjuser.Model.Dto;

import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * <p>
 * 修改用户信息的表单，带有密码
 * </p>
 * <p>
 * 继承自 {@link UserDTO}，在用户基础信息之上追加「原始密码」和「新密码」两个字段，
 * 用于当前登录用户自助修改个人信息（含改密）的场景。
 * </p>
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Schema(description = "修改用户信息的表单，带有密码")
public class UserFormDTO extends UserDTO {

    @Schema(description = "原始密码", example = "123321")
    @NotNull
    private String oldPassword;

    @Schema(description = "新密码", example = "123321")
    @NotNull
    private String password;
}
