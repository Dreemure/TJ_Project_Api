package com.tjxt.tjuser.Controller;

import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjuser.Constants.UserErrorInfo;
import com.tjxt.tjuser.Entity.User;
import com.tjxt.tjuser.Entity.UserDetail;
import com.tjxt.tjuser.Enums.UserStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import com.tjxt.tjuser.Model.Dto.UpdatePhoneDTO;
import com.tjxt.tjuser.Model.Dto.UserFormDTO;
import com.tjxt.tjuser.Model.Vo.UserDetailVO;
import com.tjxt.tjuser.Service.ICodeService;
import com.tjxt.tjuser.Service.IUserDetailService;
import com.tjxt.tjuser.Service.IUserService;
import com.tjxt.tjmicroservice.Model.Dto.User.LoginFormDTO;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * <p>
 * 用户管理接口
 * </p>
 * <p>
 * 面向用户主表（{@code user}）与用户详情表（{@code user_detail}）的通用接口，
 * 覆盖新增/更新用户、重置密码、状态修改、当前登录用户信息查询，
 * 以及供其它微服务内部调用（gRPC 之外的 HTTP 兜底）的若干查询接口。
 * </p>
 *
 * @since 2022-07-12
 */
@Tag(name = "用户管理接口", description = "用户管理相关接口")
@RestController
@RequestMapping("/v2/users")
@RequiredArgsConstructor
public class UserController {

    private final IUserService userService;

    private final IUserDetailService detailService;

    /** 验证码服务：发送/校验短信验证码（注册、验证码登录、找回密码都要用） */
    private final ICodeService codeService;

    /**
     * 新增用户，一般是员工或教师。
     *
     * @param userDTO 用户信息（type 必填）
     * @return 新增用户的id
     */
    @Operation(summary = "新增用户，一般是员工或教师")
    @PostMapping
    @PreAuthorize("hasAuthority('user:manage')") // 原：@PreAuthorize("hasRole('STAFF')")
    public Long saveUser(@Valid @RequestBody UserDTO userDTO) {
        userDTO.setId(null);
        return userService.saveUser(userDTO);
    }

    /**
     * 更新用户信息。
     *
     * @param userDTO 用户信息
     * @param id 用户id
     */
    @Operation(summary = "更新用户信息")
    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('user:manage')") // 原：@PreAuthorize("hasRole('STAFF')")
    public void updateUser(
            @Parameter(description = "用户id", example = "1", required = true)
            @PathVariable("id") Long id,
            @RequestBody UserDTO userDTO) {
        // 路径上的 id 才是权威的。老代码只声明了 /{id} 却没绑定该参数，id 只能由请求体带上，
        // 前端只传路径 id 时会因 id 为空更新失败（MyBatis-Plus 会直接报 id 不能为空）。
        // 新项目同类接口（QuestionController）都是"路径 id 覆盖请求体 id"，这里对齐。
        userDTO.setId(id);
        userService.updateUser(userDTO);
    }

    /**
     * 更新当前登录用户信息，可修改密码。
     *
     * @param userDTO 用户表单，含原始密码与新密码
     */
    @Operation(summary = "更新当前登录用户信息，可修改密码")
    @PutMapping
    public void updateCurrentUser(@Valid @RequestBody UserFormDTO userDTO) {
        userService.updateUserWithPassword(userDTO);
    }

    /**
     * 修改当前登录用户的绑定手机号。
     *
     * <p>身份从 {@code UserContext} 取（网关透传的 {@code user-info}），
     * <b>不从路径/请求体里传 id</b> —— 那样等于允许改别人的手机号。</p>
     *
     * <p>此入口校验新手机号的格式和占用状态，尚未验证用户是否持有该号码。</p>
     *
     * @param dto 只含新手机号（格式由 {@code @Pattern} 校验）
     */
    @Operation(summary = "修改当前登录用户的手机号")
    @PutMapping("/phone")
    public void updateCurrentUserPhone(@Valid @RequestBody UpdatePhoneDTO dto) {
        userService.updateCurrentUserPhone(dto.getCellPhone());
    }

    /**
     * 重置密码为默认密码。
     *
     * @param userId 要重置的用户的id
     */
    @Operation(summary = "重置密码")
    @PutMapping("/{id}/password/default")
    @PreAuthorize("hasRole('STAFF')")
    public void resetPassword(
            @Parameter(name = "id", description = "要重置的用户的id", example = "1", in = ParameterIn.PATH)
            @PathVariable("id") Long userId) {
        userService.resetPassword(userId);
    }

    /**
     * 修改用户状态，status=0为禁用，status=1为正常。
     *
     * @param userId 要修改的用户的id
     * @param status 状态
     */
    @Operation(summary = "修改用户状态, status=0为禁用，status=1为正常")
    @PutMapping("/{id}/status/{status}")
    @PreAuthorize("hasRole('STAFF')")
    public void updateUserStatus(
            @Parameter(name = "id", description = "要重置的用户的id", example = "1", in = ParameterIn.PATH)
            @PathVariable("id") Long userId,
            @Parameter(name = "status", description = "状态", example = "1", in = ParameterIn.PATH)
            @PathVariable("status") Integer status
    ) {
        userService.updateUserStatus(userId, UserStatus.of(status));
    }

    /**
     * 获取当前登录用户信息。
     *
     * @return 用户详情
     */
    @Operation(summary = "获取当前登录用户信息")
    @GetMapping(value = "/me")
    public UserDetailVO me() {
        return userService.myInfo();
    }

    /**
     * 根据id查询用户信息。
     *
     * @param id 用户id
     * @return 用户信息
     */
    @Operation(summary = "根据id查询用户信息")
    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('user:view')") // 原：@PreAuthorize("hasRole('STAFF')")
    public UserDTO queryUserById(
            @Parameter(name = "id", description = "用户id", in = ParameterIn.PATH) @PathVariable("id") Long id) {
        UserDetail userDetail = detailService.queryById(id);
        return BeanUtils.copyBean(userDetail, UserDTO.class, (d, u) -> u.setType(d.getType().getValue()));
    }

    /**
     * 登录接口：校验登录表单并返回登录用户信息。
     *
     * @param loginDTO 登录表单
     * @param isStaff  是否是后台登录
     * @return 登录用户信息
     */
    @Hidden
    @PostMapping("/detail/{isStaff}")
    public LoginUserDTO queryUserDetail(
            @Valid @RequestBody LoginFormDTO loginDTO,
            @Parameter(name = "isStaff", description = "是否是后台登录", in = ParameterIn.PATH)
            @PathVariable("isStaff") boolean isStaff) {
        return userService.queryUserDetail(loginDTO, isStaff);
    }

    /**
     * <h1>根据id批量查询用户信息</h1>
     *
     * @param ids 用户id集合
     * @return 用户集合
     */
    @Hidden
    @GetMapping("/list")
    public List<UserDTO> queryUserByIds(
            @Parameter(name = "ids", description = "用户id的列表") @RequestParam("ids") List<Long> ids) {
        if (CollUtils.isEmpty(ids)) {
            return CollUtils.emptyList();
        }
        // 1.查询列表
        List<UserDetail> list = detailService.queryByIds(ids);
        // 2.转换；匿名或非员工请求只返回公开名片字段
        boolean staff = isStaffRequest();
        return BeanUtils.copyList(list, UserDTO.class, (d, u) -> {
            u.setType(d.getType().getValue());
            if (!staff) {
                maskUser(u);
            }
        });
    }

    /** 请求方是否员工；网关白名单放行的匿名请求没有认证信息。 */
    private static boolean isStaffRequest() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.isAuthenticated()
                && authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_STAFF".equals(a.getAuthority()));
    }

    /**
     * 匿名或非员工查询只保留公开名片字段：id、姓名、头像、简介、类型。
     * 手机号、邮箱、单位等一律置空，避免匿名枚举拿到联系方式。
     */
    static void maskUser(UserDTO user) {
        user.setCellPhone(null);
        user.setRoleId(null);
        user.setJob(null);
        user.setPhoto(null);
        user.setUsername(null);
        user.setEmail(null);
        user.setQq(null);
        user.setProvince(null);
        user.setCity(null);
        user.setDistrict(null);
        user.setGender(null);
    }

    /**
     * 查询用户类型。
     *
     * @param id 用户id
     * @return 用户类型，0-普通学员，1-老师，2-其他员工
     */
    @Hidden
    @GetMapping("/{id}/type")
    @PreAuthorize("hasAuthority('user:view')") // 原：@PreAuthorize("hasRole('STAFF')")
    public Integer queryUserType(
            @Parameter(name = "id", description = "用户id", in = ParameterIn.PATH) @PathVariable("id") Long id) {
        User user = userService.getById(id);
        if (user == null) {
            throw new BadRequestException(UserErrorInfo.Msg.USER_ID_NOT_EXISTS);
        }
        return user.getType().getValue();
    }

    /**
     * 根据手机号换取用户id。
     *
     * @param phone 手机号
     * @return 用户id
     */
    @Hidden
    @GetMapping("/ids")
    @PreAuthorize("hasAuthority('user:view')") // 原：@PreAuthorize("hasRole('STAFF')")
    public Long exchangeUserIdWithPhone(
            @Parameter(name = "phone", description = "手机号") @RequestParam("phone") String phone) {
        return userService.exchangeUserIdWithPhone(phone);
    }

    /**
     * 检查用户手机号是否存在。
     *
     * @param cellPhone 手机号
     * @return true：手机号可用（不存在）；false：手机号已存在
     */
    @Operation(summary = "检查用户手机号是否存在")
    @GetMapping("checkCellphone")
    public Boolean checkCellPhone(
            @Parameter(name = "cellphone", description = "手机号") @RequestParam("cellphone") String cellPhone) {
        return !userService.checkCellPhone(cellPhone);
    }

    /**
     * 发送短信验证码（注册、验证码登录、找回密码共用）。
     *
     * <p>老项目没有暴露这个入口（{@code ICodeService#sendVerifyCode} 全仓库无调用方），
     * 导致"验证码登录 / 手机号注册"两条路都拿不到验证码，属于功能缺口，这里补上。</p>
     *
     * <p><b>为什么不需要额外做防刷</b>：{@code sendVerifyCode} 在 TTL（5 分钟）内已有验证码时
     * 会复用旧码、不再重复发短信，天然按"手机号 + 5 分钟"限流。若要更严（例如按 IP 限流、
     * 图形验证码），应在网关或本接口前置一层，而不是改 {@code ICodeService}。</p>
     * @param phone 手机号
     */
    @Operation(summary = "发送短信验证码")
    @PostMapping("/verify-code")
    public void sendVerifyCode(
            @Parameter(description = "手机号", example = "13800010004", required = true)
            @RequestParam("phone") String phone) {
        codeService.sendVerifyCode(phone);
    }
}
