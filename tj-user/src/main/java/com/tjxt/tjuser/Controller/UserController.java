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
import com.tjxt.tjuser.Model.Dto.UnbindEmailDTO;
import com.tjxt.tjuser.Model.Dto.UpdateEmailDTO;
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
     * <p><b>【生产级换绑手机号完整流程（仅作注释，未改当前逻辑）】</b></p>
     * <pre>
     * Step 1：验证原手机号归属
     *   - 调用 POST /v2/users/verify-code（scene=BIND_OLD_PHONE）向当前绑定手机号发码；
     *   - 提交原号验证码核验通过后，服务端生成一次性短期凭证 ticket（Redis: phone:rebind:ticket:{userId}, TTL 10min）；
     *   - 若原号码已停用，走人工申诉/实名验证通道，不能直接跳过原号校验。
     * Step 2：验证新手机号归属并原子换绑
     *   - 向新手机号发码（scene=BIND_NEW_PHONE，发送前检查新号未被其他账号占用）；
     *   - PUT /v2/users/phone 携带 { ticket, cellPhone, code }；
     *   - 服务端依次校验：ticket 有效且归属当前 userId → 新号验证码通过（一次性消费）→ 新号唯一性；
     *   - 事务内更新手机号/盲索引，删除 ticket，吊销旧登录会话（revokeAccountSessions），
     *     并向原号/新号发送"手机号已变更"安全提醒。
     * </pre>
     *
     * @param dto 只含新手机号（格式由 {@code @Pattern} 校验）
     */
    @Operation(summary = "修改当前登录用户的手机号")
    @PutMapping("/phone")
    public void updateCurrentUserPhone(@Valid @RequestBody UpdatePhoneDTO dto) {
        userService.updateCurrentUserPhone(dto.getCellPhone());
    }

    /**
     * 绑定或修改当前登录用户的邮箱。
     *
     * <p>身份从 {@code UserContext} 取，不从路径/请求体传 id；当前仅校验邮箱格式，
     * 生产环境应先向目标邮箱发验证码/确认链接，确认归属后再更新。</p>
     *
     * @param dto 含新的邮箱地址（格式由 {@code @Pattern} 校验）
     */
    @Operation(summary = "绑定或修改当前登录用户的邮箱")
    @PutMapping("/email")
    public void updateCurrentUserEmail(@Valid @RequestBody UpdateEmailDTO dto) {
        userService.updateCurrentUserEmail(dto.getEmail());
    }

    /**
     * 解绑当前登录用户的邮箱（幂等：未绑定时直接成功返回）。
     *
     * <p>身份从 {@code UserContext} 取；若请求体携带 {@code password} 则校验当前密码作为二次确认，
     * 不传请求体也可直接解绑。生产环境建议强制要求密码或邮箱/短信验证码。</p>
     *
     * @param dto 可选的二次校验表单（含当前密码）
     */
    @Operation(summary = "解绑当前登录用户的邮箱")
    @DeleteMapping("/email")
    public void unbindCurrentUserEmail(@RequestBody(required = false) UnbindEmailDTO dto) {
        userService.unbindCurrentUserEmail(dto == null ? null : dto.getPassword());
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
     * <p><b>为什么当前未额外加防刷</b>：{@code sendVerifyCode} 在 TTL（5 分钟）内已有验证码时
     * 会复用旧码、不再重复发短信，天然按"手机号 + 5 分钟"限流。若要上线生产，
     * 应在网关或本接口前置以下流程（详见 {@code CodeServiceImpl} 类注释）：
     * 1) 请求体改为传递 {@code phone + scene + captchaToken}，先核验图形/滑块验证码；
     * 2) 按客户端 IP 与手机号分别做 60 秒冷却及日频控；
     * 3) 按 {@code scene} 隔离 Redis key 与短信模板，校验侧同步做失败次数上限与 Lua 原子消费。</p>
     *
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
