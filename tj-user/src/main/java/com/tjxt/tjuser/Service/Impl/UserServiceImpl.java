package com.tjxt.tjuser.Service.Impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.TypeReference;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjcommon.Cache.RedisCacheHelper;
import com.tjxt.tjcommon.Enums.UserType;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.ForbiddenException;
import com.tjxt.tjcommon.Exceptions.UnauthorizedException;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjcommon.Security.SensitiveFieldCrypto;
import com.tjxt.tjcommon.Utils.AssertUtils;
import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.StringUtils;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Client.AuthGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.Auth.RoleDTO;
import com.tjxt.tjmicroservice.Model.Dto.User.LoginFormDTO;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import com.tjxt.tjuser.Constants.UserConstants;
import com.tjxt.tjuser.Entity.User;
import com.tjxt.tjuser.Entity.UserDetail;
import com.tjxt.tjuser.Enums.UserStatus;
import com.tjxt.tjuser.Mapper.UserMapper;
import com.tjxt.tjuser.Model.Dto.UserFormDTO;
import com.tjxt.tjuser.Model.Vo.UserDetailVO;
import com.tjxt.tjuser.Service.ICodeService;
import com.tjxt.tjuser.Service.IUserDetailService;
import com.tjxt.tjuser.Service.IUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static com.tjxt.tjuser.Constants.UserConstants.DEFAULT_PASSWORD;
import static com.tjxt.tjuser.Constants.UserConstants.DEMO_ADMIN_PASSWORD;
import static com.tjxt.tjuser.Constants.UserConstants.INITIAL_ADMIN_ID;
import static com.tjxt.tjuser.Constants.UserConstants.STUDENT_ROLE_ID;
import static com.tjxt.tjuser.Constants.UserConstants.STUDENT_ROLE_NAME;
import static com.tjxt.tjuser.Constants.UserConstants.TEACHER_ROLE_ID;
import static com.tjxt.tjuser.Constants.UserConstants.TEACHER_ROLE_NAME;
import static com.tjxt.tjcommon.Constants.RegexConstants.PHONE_PATTERN;
import static com.tjxt.tjuser.Constants.UserErrorInfo.Msg.EMAIL_SAME_AS_CURRENT;
import static com.tjxt.tjuser.Constants.UserErrorInfo.Msg.ILLEGAL_LOGIN_TYPE;
import static com.tjxt.tjuser.Constants.UserErrorInfo.Msg.INVALID_UN;
import static com.tjxt.tjuser.Constants.UserErrorInfo.Msg.INVALID_UN_OR_PW;
import static com.tjxt.tjuser.Constants.UserErrorInfo.Msg.INVALID_USER_TYPE;
import static com.tjxt.tjuser.Constants.UserErrorInfo.Msg.PHONE_ALREADY_BOUND;
import static com.tjxt.tjuser.Constants.UserErrorInfo.Msg.PHONE_ALREADY_EXISTS;
import static com.tjxt.tjuser.Constants.UserErrorInfo.Msg.PHONE_NOT_EXISTS;
import static com.tjxt.tjuser.Constants.UserErrorInfo.Msg.PHONE_SAME_AS_CURRENT;
import static com.tjxt.tjuser.Constants.UserErrorInfo.Msg.USER_FROZEN;
import static com.tjxt.tjuser.Constants.UserErrorInfo.Msg.USER_ID_NOT_EXISTS;

/**
 * <p>
 * 学员用户表 服务实现类
 * </p>
 * <p>
 * 依赖说明：{@code AuthGrpcClient} 只用于 {@link #myInfo()} 反查员工角色名，
 * 底层失败会降级返回 null，因此这里必须对 null 做兜底，不能直接取字段。</p>
 *
 * @author Dream
 */
@Service
@RequiredArgsConstructor
public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements IUserService {

    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger(UserServiceImpl.class);

    private static final Duration PROFILE_TTL = Duration.ofMinutes(15);
    private static final Duration NULL_TTL = Duration.ofSeconds(45);

    private final RedisCacheHelper cacheHelper;

    private final SensitiveFieldCrypto fieldCrypto;

    /** 密码加密器，Bean 由 {@code Config/UserConfig} 提供 */
    private final PasswordEncoder passwordEncoder;

    /** 短信验证码服务（验证码登录、按手机号注册/改密都要用） */
    private final ICodeService codeService;

    /** 认证服务客户端：按 roleId 查角色名 */
    private final AuthGrpcClient authClient;

    /** 用户详情服务：账号与档案信息分开存，很多场景要一起用 */
    private final IUserDetailService detailService;
    private final StringRedisTemplate stringRedisTemplate;

    @Value("${tj.user.demo-admin.enabled:false}")
    private boolean demoAdminEnabled;

    // ==================== 登录 ====================

    @Override
    public LoginUserDTO queryUserDetail(LoginFormDTO loginDTO, boolean isStaff) {
        // 1.判断登录方式（type 为 null 时直接判定为非法登录方式，避免拆箱 NPE）
        Integer type = loginDTO.getType();
        if (type == null) {
            throw new BadRequestException(ILLEGAL_LOGIN_TYPE);
        }
        User user = null;
        // 2.用户名和密码登录
        if (type == 1) {
            user = loginByPw(loginDTO);
        }
        // 3.验证码登录
        if (type == 2) {
            user = loginByVerifyCode(loginDTO.getCellPhone(), loginDTO.getPassword());
        }
        // 4.错误的登录方式
        if (user == null) {
            throw new BadRequestException(ILLEGAL_LOGIN_TYPE);
        }
        // 5.判断用户类型与登录方式是否匹配：管理端要求"不是学生"，学生端要求"是学生"，两者必须互斥
        if (isStaff ^ (user.getType() != UserType.STUDENT)) {
            throw new BadRequestException(isStaff ? "非管理端用户" : "非学生端用户");
        }
        // 6.封装返回（用户类型参与下游权限判断，用户档案由其它接口查询）
        LoginUserDTO userDTO = new LoginUserDTO();
        userDTO.setUserId(user.getId());
        userDTO.setRoleId(handleRoleId(user));
        userDTO.setType(user.getType().getValue());
        return userDTO;
    }

    /**
     * 用户名/手机号 + 密码登录。
     *
     * @param loginDTO 登录表单
     * @return 校验通过的账号
     */
    public User loginByPw(LoginFormDTO loginDTO) {
        // 1.数据校验
        String username = loginDTO.getUsername();
        String cellPhone = loginDTO.getCellPhone();
        if (StringUtils.isBlank(username) && StringUtils.isBlank(cellPhone)) {
            throw new BadRequestException(INVALID_UN);
        }
        // 2.根据用户名或手机号查询
        String phone = StringUtils.isNotBlank(cellPhone)
                ? cellPhone
                : StringUtils.isNotBlank(username) && username.matches(PHONE_PATTERN) ? username : null;
        User user = phone != null
                ? lambdaQuery().eq(User::getCellPhoneHash, fieldCrypto.blindIndex(phone)).one()
                : lambdaQuery().eq(User::getUsername, username).one();
        AssertUtils.isNotNull(user, INVALID_UN_OR_PW);
        // 3.校验是否禁用
        if (user.getStatus() == UserStatus.FROZEN) {
            throw new ForbiddenException(USER_FROZEN);
        }
        if (!demoAdminEnabled && user.getType() == UserType.STAFF && Long.valueOf(INITIAL_ADMIN_ID).equals(user.getId())
                && DEMO_ADMIN_PASSWORD.equals(loginDTO.getPassword())) {
            throw new BadRequestException(INVALID_UN_OR_PW);
        }
        // 4.校验密码
        if (!passwordEncoder.matches(loginDTO.getPassword(), user.getPassword())) {
            throw new BadRequestException(INVALID_UN_OR_PW);
        }
        // 5.历史裸 bcrypt 顺手升级为带 {bcrypt} 前缀（失败不影响登录）
        upgradeLegacyPassword(user, loginDTO.getPassword());
        return user;
    }

    /**
     * 登录成功后，把库中不带 {@code {id}} 前缀的历史 bcrypt 密文升级为 {@code {bcrypt}} 编码。
     * <p>只在登录这一条可控路径上做，失败只记日志，避免影响登录。</p>
     *
     * @param user        校验通过的账号
     * @param rawPassword 本次登录输入的明文密码
     */
    private void upgradeLegacyPassword(User user, String rawPassword) {
        String stored = user.getPassword();
        if (!org.springframework.util.StringUtils.hasText(stored) || stored.startsWith("{")
                || !org.springframework.util.StringUtils.hasText(rawPassword)) {
            return;
        }
        try {
            lambdaUpdate()
                    .eq(User::getId, user.getId())
                    .set(User::getPassword, passwordEncoder.encode(rawPassword))
                    .update();
            LOGGER.info("登录成功后将历史 bcrypt 密码升级为带前缀编码，userId={}", user.getId());
        } catch (Exception e) {
            LOGGER.warn("历史 bcrypt 密码升级失败，userId={}", user.getId(), e);
        }
    }

    /**
     * 手机号 + 短信验证码登录。
     *
     * @param phone 手机号
     * @param code  验证码
     * @return 校验通过的账号
     */
    public User loginByVerifyCode(String phone, String code) {
        // 1.校验验证码
        codeService.verifyCode(phone, code);
        // 2.根据手机号查询
        User user = lambdaQuery().eq(User::getCellPhoneHash, fieldCrypto.blindIndex(phone)).one();
        if (user == null) {
            throw new BadRequestException(PHONE_NOT_EXISTS);
        }
        // 3.校验是否禁用
        if (user.getStatus() == UserStatus.FROZEN) {
            throw new ForbiddenException(USER_FROZEN);
        }
        return user;
    }

    /**
     * 计算登录用户的角色id。
     * <p>学生/教师的角色是业务固定的，直接取常量；员工的角色可配置，需要查 user_detail。</p>
     *
     * @param user 账号
     * @return 角色id
     */
    private Long handleRoleId(User user) {
        UserType userType = user.getType();
        if (userType == null) {
            // 库里 type 出现约定之外的值时，枚举映射会得到 null，这里给出明确提示而不是 NPE
            throw new BadRequestException(INVALID_USER_TYPE);
        }
        Long roleId = 0L;
        switch (userType) {
            case STUDENT -> roleId = STUDENT_ROLE_ID;
            case TEACHER -> roleId = TEACHER_ROLE_ID;
            case STAFF -> {
                UserDetail detail = detailService.getById(user.getId());
                // 老代码这里不判空，详情缺失时会 NPE 并被 gRPC 当成 INTERNAL 抛出；
                // 员工角色必须来自详情表，缺失属于数据异常，给出业务异常更利于定位
                if (detail == null) {
                    throw new BadRequestException(USER_ID_NOT_EXISTS);
                }
                roleId = detail.getRoleId();
            }
        }
        return roleId;
    }

    // ==================== 密码 ====================

    @Override
    public void resetPassword(Long userId) {
        User user = new User();
        user.setId(userId);
        user.setPassword(passwordEncoder.encode(DEFAULT_PASSWORD));
        AssertUtils.isTrue(updateById(user), USER_ID_NOT_EXISTS);
        revokeAccountSessions(userId);
    }

    @Override
    public void updateUserStatus(Long userId, UserStatus status) {
        if (status == null) {
            throw new BadRequestException("无效的账号状态");
        }
        User user = new User();
        user.setId(userId);
        user.setStatus(status);
        AssertUtils.isTrue(updateById(user), USER_ID_NOT_EXISTS);
        revokeAccountSessions(userId);
        evictUserCache(userId);
    }

    @Override
    public void updatePasswordByPhone(String cellPhone, String code, String password) {
        // 1.验证码校验
        codeService.verifyCode(cellPhone, code);
        // 2.查询用户
        User oldUser = lambdaQuery()
                .eq(User::getCellPhoneHash, fieldCrypto.blindIndex(cellPhone))
                .one();
        if (oldUser == null) {
            // 手机号不存在
            throw new BadRequestException(PHONE_NOT_EXISTS);
        }
        // 3.修改密码
        // 注意：老代码此处写的是 user.setId(user.getId())（刚 new 出来的对象 id 为 null），
        // 更新必然失败；按业务语义修正为"被查询到的那条记录"的 id，其余逻辑不变。
        User user = new User();
        user.setId(oldUser.getId());
        user.setPassword(passwordEncoder.encode(password));
        AssertUtils.isTrue(updateById(user), USER_ID_NOT_EXISTS);
        revokeAccountSessions(oldUser.getId());
    }

    // ==================== 当前登录用户 ====================

    @Override
    public UserDetailVO myInfo() {
        // 1.获取登录用户id
        Long userId = UserContext.getUser();
        if (userId == null) {
            return null;
        }
        return cacheHelper.getOrLoad(
                UserConstants.myInfo(userId),
                new TypeReference<UserDetailVO>() {
                },
                PROFILE_TTL,
                NULL_TTL,
                () -> loadMyInfo(userId));
    }

    private UserDetailVO loadMyInfo(Long userId) {
        UserDetail userDetail = detailService.queryById(userId);
        AssertUtils.isNotNull(userDetail, USER_ID_NOT_EXISTS);
        UserType type = userDetail.getType();
        UserDetailVO vo = BeanUtils.toBean(userDetail, UserDetailVO.class);
        if (type != null) {
            switch (type) {
                case STAFF -> {
                    RoleDTO roleDTO = authClient.queryRoleById(userDetail.getRoleId());
                    vo.setRoleName(roleDTO == null ? "" : roleDTO.getName());
                }
                case STUDENT -> vo.setRoleName(STUDENT_ROLE_NAME);
                case TEACHER -> vo.setRoleName(TEACHER_ROLE_NAME);
            }
        }
        return vo;
    }

    // ==================== 用户新增/更新 ====================

    @Override
    @Transactional
    public Long saveUser(UserDTO userDTO) {
        // 1.解析用户类型（老代码直接 UserType.of(userDTO.getType())，type 为 null 时会拆箱 NPE）
        Integer typeValue = userDTO.getType();
        if (typeValue == null) {
            throw new BadRequestException(INVALID_USER_TYPE);
        }
        UserType type = UserType.of(typeValue);
        // 2.保存用户基本信息：新用户统一给默认密码，由用户后续自行修改
        User user = new User();
        user.setPassword(passwordEncoder.encode(DEFAULT_PASSWORD));
        user.setCellPhone(userDTO.getCellPhone());
        user.setCellPhoneHash(fieldCrypto.blindIndex(userDTO.getCellPhone()));
        user.setUsername(accountNameForPhone(userDTO.getCellPhone()));
        user.setType(type);
        save(user);
        // 3.新增详情：id 与账号表共用同一个主键
        UserDetail detail = BeanUtils.toBean(userDTO, UserDetail.class);
        detail.setId(user.getId());
        detail.setType(type);
        if (type == UserType.TEACHER) {
            // 老师角色是固定的，不需要前端传
            detail.setRoleId(TEACHER_ROLE_ID);
        } else {
            // 员工（以及其它非老师类型）必须是"后台分配角色"，否则登录后拿不到 roleId
            if (userDTO.getRoleId() == null) {
                throw new BadRequestException("员工角色信息不能为空");
            }
        }
        detailService.save(detail);
        evictUserCache(user.getId());
        return user.getId();
    }

    @Override
    @Transactional
    public void updateUser(UserDTO userDTO) {
        // 1.如果传递了手机号，则修改手机号（用户名与手机号保持一致的既有约定）
        String cellphone = userDTO.getCellPhone();
        if (StringUtils.isNotBlank(cellphone)) {
            User user = new User();
            user.setId(userDTO.getId());
            user.setCellPhone(cellphone);
            user.setCellPhoneHash(fieldCrypto.blindIndex(cellphone));
            user.setUsername(accountNameForPhone(cellphone));
            updateById(user);
        }
        // 2.修改详情：type 不允许通过该接口变更
        UserDetail detail = BeanUtils.toBean(userDTO, UserDetail.class);
        detail.setType(null);
        UserDetail previous = detail.getRoleId() == null ? null : detailService.getById(userDTO.getId());
        detailService.updateById(detail);
        boolean changedRole = previous != null && !detail.getRoleId().equals(previous.getRoleId());
        if (changedRole || StringUtils.isNotBlank(cellphone)) {
            revokeAccountSessions(userDTO.getId());
        }
        evictUserCache(userDTO.getId());
    }

    @Override
    public void updateUserWithPassword(UserFormDTO userDTO) {
        // 1.尝试更新密码
        String pw = userDTO.getPassword();
        String oldPw = userDTO.getOldPassword();
        // 注意：老代码第二个条件重复判断了 pw（pw && pw），按语义修正为 oldPw —— 只有新旧密码都给了才改密
        if (StringUtils.isNotBlank(pw) && StringUtils.isNotBlank(oldPw)) {
            Long userId = UserContext.getUser();
            // 1.1.查询用户
            User user = getById(userId);
            // 1.2.校验
            if (user == null) {
                throw new UnauthorizedException(USER_ID_NOT_EXISTS);
            }
            // 1.3.校验密码
            if (!passwordEncoder.matches(oldPw, user.getPassword())) {
                // 密码不一致
                throw new UnauthorizedException(INVALID_UN_OR_PW);
            }
            // 1.4.修改密码
            user = new User();
            user.setId(userId);
            user.setPassword(passwordEncoder.encode(pw));
            AssertUtils.isTrue(updateById(user), USER_ID_NOT_EXISTS);
            revokeAccountSessions(userId);
        }
        // 2.更新用户详情：角色与类型不允许用户自助修改
        UserDetail detail = BeanUtils.toBean(userDTO, UserDetail.class);
        detail.setRoleId(null);
        detail.setType(null);
        detailService.updateById(detail);
        evictUserCache(UserContext.getUser());
    }

    @Override
    public void addUserByPhone(User user, String code) {
        // 1.验证码校验
        codeService.verifyCode(user.getCellPhone(), code);
        // 2.判断手机号是否存在
        String phoneHash = fieldCrypto.blindIndex(user.getCellPhone());
        long count = lambdaQuery().eq(User::getCellPhoneHash, phoneHash).count();
        if (count > 0) {
            throw new BadRequestException(PHONE_ALREADY_EXISTS);
        }
        // 3.加密密码
        user.setPassword(passwordEncoder.encode(user.getPassword()));
        // 4.新增：注册场景用户名默认取手机号
        user.setCellPhoneHash(phoneHash);
        user.setUsername(accountNameForPhone(user.getCellPhone()));
        save(user);
        evictUserCache(user.getId());
    }

    /**
     * 按用户id修改手机号（用户名同步改成手机号）。
     * <p>老接口保留：更新用户详情时若手机号发生变化，详情表的写操作与账号表的写操作要分开处理。</p>
     *
     * @param id        用户id
     * @param cellPhone 新手机号；为空表示不修改
     */
    public void updatePhoneById(Long id, String cellPhone) {
        // 1.1.判断是否需要修改手机号
        if (StringUtils.isNotBlank(cellPhone)) {
            // 1.2.需要修改，封装数据
            User user = new User();
            user.setId(id);
            user.setUsername(accountNameForPhone(cellPhone));
            user.setCellPhone(cellPhone);
            user.setCellPhoneHash(fieldCrypto.blindIndex(cellPhone));
            // 1.3.修改
            updateById(user);
            revokeAccountSessions(id);
            evictUserCache(id);
        }
    }

    private void revokeAccountSessions(Long userId) {
        Runnable revoke = () -> stringRedisTemplate.opsForValue().set(
                com.tjxt.tjcommon.Constants.AuthConstants.ACCOUNT_SESSIONS_REVOKED_AT + userId,
                Long.toString(System.currentTimeMillis()));
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    revoke.run();
                }
            });
        } else {
            revoke.run();
        }
    }

    @Override
    public void updateCurrentUserPhone(String cellPhone) {
        // [生产流程参考见 UserController#updateCurrentUserPhone 注释]
        // 生产换绑应分两步：先核验原手机号签发一次性 rebind ticket，再核验新手机号验证码后才执行换绑。
        // 使用微服务 SDK 的 UserContextFilter 解析身份，当前请求只能修改自己的手机号。
        Long userId = UserContext.getUser();
        if (userId == null) {
            throw new BadRequestException("未登录");
        }
        // 2.改成自己当前的号码：直接拒绝而不是"静默成功"。
        //   为什么：唯一性校验会把自己排除掉（ne(id)），不拦的话这次调用会返回 200 但什么也没发生，
        //   用户会以为换绑成功了。
        User current = getById(userId);
        if (current == null) {
            throw new BadRequestException(USER_ID_NOT_EXISTS);
        }
        if (cellPhone.equals(current.getCellPhone())) {
            throw new BadRequestException(PHONE_SAME_AS_CURRENT);
        }
        // 应用层检查其他账号是否占用了此号码。数据库按手机号盲索引和用户类型做联合唯一约束。
        long bound = lambdaQuery()
                .eq(User::getCellPhoneHash, fieldCrypto.blindIndex(cellPhone))
                .ne(User::getId, userId)
                .count();
        if (bound > 0) {
            throw new BadRequestException(PHONE_ALREADY_BOUND);
        }
        // 复用统一的手机号更新逻辑，同步登录名和盲索引，并撤销既有会话。
        updatePhoneById(userId, cellPhone);
    }

    @Override
    @Transactional
    public void updateCurrentUserEmail(String email) {
        Long userId = UserContext.getUser();
        if (userId == null) {
            throw new BadRequestException("未登录");
        }
        String normalized = StringUtils.trimToEmpty(email);
        if (StringUtils.isBlank(normalized)) {
            throw new BadRequestException("邮箱不能为空");
        }
        UserDetail current = detailService.getById(userId);
        if (current == null) {
            throw new BadRequestException(USER_ID_NOT_EXISTS);
        }
        if (normalized.equalsIgnoreCase(StringUtils.trimToEmpty(current.getEmail()))) {
            throw new BadRequestException(EMAIL_SAME_AS_CURRENT);
        }
        // email 列配置了 EncryptedStringTypeHandler，updateById 会自动按 AES-256-GCM 加密落库
        UserDetail patch = new UserDetail();
        patch.setId(userId);
        patch.setEmail(normalized);
        detailService.updateById(patch);
        evictUserCache(userId);
    }

    @Override
    @Transactional
    public void unbindCurrentUserEmail(String password) {
        Long userId = UserContext.getUser();
        if (userId == null) {
            throw new BadRequestException("未登录");
        }
        User user = getById(userId);
        if (user == null) {
            throw new BadRequestException(USER_ID_NOT_EXISTS);
        }
        // 传入当前密码时做二次确认（防止登录态泄露后直接解绑）；未传则兼容无 body 的 DELETE 请求
        if (StringUtils.isNotBlank(password) && !passwordEncoder.matches(password, user.getPassword())) {
            throw new BadRequestException(INVALID_UN_OR_PW);
        }
        UserDetail detail = detailService.getById(userId);
        if (detail == null || StringUtils.isBlank(detail.getEmail())) {
            // 幂等语义：当前未绑定邮箱时直接成功返回，但仍清一次缓存避免读到脏数据
            evictUserCache(userId);
            return;
        }
        // 不能用 updateById(email=null)：MyBatis-Plus 默认 NOT_NULL 策略会跳过 null 字段导致解绑不生效；
        // 用 lambdaUpdate().set(email, null).update(new UserDetail()) 既显式写入 SQL NULL，又触发 updater 审计填充。
        detailService.lambdaUpdate()
                .eq(UserDetail::getId, userId)
                .set(UserDetail::getEmail, null)
                .update(new UserDetail());
        evictUserCache(userId);
    }

    // ==================== gRPC 契约需要的查询 ====================

    @Override
    public Long exchangeUserIdWithPhone(String phone) {
        User user = lambdaQuery()
                .eq(User::getCellPhoneHash, fieldCrypto.blindIndex(phone))
                .one();
        if (user == null) {
            throw new BadRequestException(USER_ID_NOT_EXISTS);
        }
        return user.getId();
    }

    @Override
    public Long exchangeUserIdWithWxOpenid(String openid) {
        if (StringUtils.isBlank(openid)) {
            return null;
        }
        User user = lambdaQuery().eq(User::getWxOpenid, openid.trim()).one();
        return user == null ? null : user.getId();
    }

    @Override
    @Transactional
    public void bindWxOpenid(Long userId, String openid, String unionid) {
        if (userId == null || StringUtils.isBlank(openid)) {
            throw new BadRequestException("微信绑定参数不完整");
        }
        User current = getById(userId);
        if (current == null || current.getType() != UserType.STUDENT) {
            throw new BadRequestException("学生账号不存在");
        }
        User owner = lambdaQuery().eq(User::getWxOpenid, openid.trim()).one();
        if (owner != null && !userId.equals(owner.getId())) {
            throw new BadRequestException("该微信账号已经绑定其他学生账号");
        }
        current.setWxOpenid(openid.trim())
                .setWxUnionid(StringUtils.isNotBlank(unionid) ? unionid.trim() : null);
        updateById(current);
    }

    @Override
    public Boolean checkCellPhone(String phone) {
        return lambdaQuery()
                .eq(User::getCellPhoneHash, fieldCrypto.blindIndex(phone))
                .count() > 0;
    }

    @Override
    public Integer queryUserType(Long id) {
        User user = getById(id);
        if (user == null) {
            throw new BadRequestException(USER_ID_NOT_EXISTS);
        }
        UserType type = user.getType();
        if (type == null) {
            // 库里 type 为约定之外的值时枚举映射得到 null，给出明确提示而不是 NPE
            throw new BadRequestException(INVALID_USER_TYPE);
        }
        return type.getValue();
    }

    @Override
    public UserDTO queryUserById(Long id) {
        if (id == null) {
            return null;
        }
        return cacheHelper.getOrLoad(
                UserConstants.userProfile(id),
                new TypeReference<UserDTO>() {
                },
                PROFILE_TTL,
                NULL_TTL,
                () -> convertToUserDTO(detailService.queryById(id)));
    }

    @Override
    public List<UserDTO> queryUserByIds(List<Long> ids) {
        if (CollUtils.isEmpty(ids)) {
            // 约定：空集合直接返回空列表，让调用方（gRPC/其它服务）无脑遍历，不必判空
            return CollUtils.emptyList();
        }
        return cacheHelper.getOrLoadBatch(
                ids,
                UserConstants::userProfile,
                new TypeReference<UserDTO>() {
                },
                PROFILE_TTL,
                NULL_TTL,
                missingIds -> BeanUtils.copyList(
                        detailService.queryByIds(missingIds),
                        UserDTO.class,
                        (UserDetail detail, UserDTO user) -> user.setType(typeValue(detail))),
                UserDTO::getId);
    }

    /**
     * 用户详情 → 用户 DTO。
     * <p>为什么要显式写转换器：{@code UserDetail.type} 是 {@code UserType} 枚举，
     * 而 {@code UserDTO.type} 是 {@code Integer}，两者名字相同但类型不同，必须手工转换。</p>
     *
     * @param userDetail 用户详情
     * @return 用户 DTO；入参为 null 时返回 null
     */
    private UserDTO convertToUserDTO(UserDetail userDetail) {
        if (userDetail == null) {
            return null;
        }
        return BeanUtils.copyBean(userDetail, UserDTO.class, (d, u) -> u.setType(typeValue(d)));
    }

    /**
     * 取 {@code UserDetail.type} 的数值。
     * <p>LEFT JOIN 未命中 user_detail 时 type 为 null，此处保留 null（而不是抛异常），
     * 由调用方按自己的兜底策略处理（如 gRPC 层用 0 兜底）。</p>
     */
    private static Integer typeValue(UserDetail detail) {
        return detail.getType() == null ? null : detail.getType().getValue();
    }

    private String accountNameForPhone(String phone) {
        return "phone-" + fieldCrypto.blindIndex(phone).substring(0, 24);
    }

    private void evictUserCache(Long userId) {
        if (userId == null) {
            return;
        }
        cacheHelper.evictAllAfterCommit(List.of(
                UserConstants.userProfile(userId),
                UserConstants.myInfo(userId)));
    }
}
