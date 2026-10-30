package com.tjxt.tjuser.Service.Impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjcommon.Enums.UserType;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.ForbiddenException;
import com.tjxt.tjcommon.Exceptions.UnauthorizedException;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjcommon.Utils.AssertUtils;
import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.StringUtils;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Client.AuthGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.Auth.RoleDTO;
import com.tjxt.tjmicroservice.Model.Dto.User.LoginFormDTO;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static com.tjxt.tjuser.Constants.UserConstants.DEFAULT_PASSWORD;
import static com.tjxt.tjuser.Constants.UserConstants.STUDENT_ROLE_ID;
import static com.tjxt.tjuser.Constants.UserConstants.STUDENT_ROLE_NAME;
import static com.tjxt.tjuser.Constants.UserConstants.TEACHER_ROLE_ID;
import static com.tjxt.tjuser.Constants.UserConstants.TEACHER_ROLE_NAME;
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
 */
@Service
@RequiredArgsConstructor
public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements IUserService {

    /** 密码加密器，Bean 由 {@code Config/UserConfig} 提供 */
    private final PasswordEncoder passwordEncoder;

    /** 短信验证码服务（验证码登录、按手机号注册/改密都要用） */
    private final ICodeService codeService;

    /** 认证服务客户端：按 roleId 查角色名 */
    private final AuthGrpcClient authClient;

    /** 用户详情服务：账号与档案信息分开存，很多场景要一起用 */
    private final IUserDetailService detailService;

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
        // 6.封装返回（只回传登录所必需的 userId 与 roleId，用户档案信息由其它接口按需查询）
        LoginUserDTO userDTO = new LoginUserDTO();
        userDTO.setUserId(user.getId());
        userDTO.setRoleId(handleRoleId(user));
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
        User user = lambdaQuery()
                .eq(StringUtils.isNotBlank(username), User::getUsername, username)
                .eq(StringUtils.isNotBlank(cellPhone), User::getCellPhone, cellPhone)
                .one();
        AssertUtils.isNotNull(user, INVALID_UN_OR_PW);
        // 3.校验是否禁用
        if (user.getStatus() == UserStatus.FROZEN) {
            throw new ForbiddenException(USER_FROZEN);
        }
        // 4.校验密码
        if (!passwordEncoder.matches(loginDTO.getPassword(), user.getPassword())) {
            throw new BadRequestException(INVALID_UN_OR_PW);
        }
        return user;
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
        User user = lambdaQuery().eq(User::getCellPhone, phone).one();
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
    }

    @Override
    public void updatePasswordByPhone(String cellPhone, String code, String password) {
        // 1.验证码校验
        codeService.verifyCode(cellPhone, code);
        // 2.查询用户
        User oldUser = lambdaQuery().eq(User::getCellPhone, cellPhone).one();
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
        updateById(user);
    }

    // ==================== 当前登录用户 ====================

    @Override
    public UserDetailVO myInfo() {
        // 1.获取登录用户id
        Long userId = UserContext.getUser();
        if (userId == null) {
            return null;
        }
        // 2.查询用户
        UserDetail userDetail = detailService.queryById(userId);
        AssertUtils.isNotNull(userDetail, USER_ID_NOT_EXISTS);
        // 3.封装vo
        UserType type = userDetail.getType();
        // 3.1.基本信息
        UserDetailVO vo = BeanUtils.toBean(userDetail, UserDetailVO.class);
        // 3.2.角色名称：员工要查 auth 服务，学生/老师用固定名称；
        //     detail 行缺失时 type 为 null（LEFT JOIN 未命中），此时不设置角色名而不是抛 NPE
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
        user.setUsername(userDTO.getCellPhone());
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
            user.setUsername(cellphone);
            updateById(user);
        }
        // 2.修改详情：type 不允许通过该接口变更
        UserDetail detail = BeanUtils.toBean(userDTO, UserDetail.class);
        detail.setType(null);
        detailService.updateById(detail);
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
            updateById(user);
        }
        // 2.更新用户详情：角色与类型不允许用户自助修改
        UserDetail detail = BeanUtils.toBean(userDTO, UserDetail.class);
        detail.setRoleId(null);
        detail.setType(null);
        detailService.updateById(detail);
    }

    @Override
    public void addUserByPhone(User user, String code) {
        // 1.验证码校验
        codeService.verifyCode(user.getCellPhone(), code);
        // 2.判断手机号是否存在
        long count = lambdaQuery().eq(User::getCellPhone, user.getCellPhone()).count();
        if (count > 0) {
            throw new BadRequestException(PHONE_ALREADY_EXISTS);
        }
        // 3.加密密码
        user.setPassword(passwordEncoder.encode(user.getPassword()));
        // 4.新增：注册场景用户名默认取手机号
        user.setUsername(user.getCellPhone());
        save(user);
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
            user.setUsername(cellPhone);
            user.setCellPhone(cellPhone);
            // 1.3.修改
            updateById(user);
        }
    }

    @Override
    public void updateCurrentUserPhone(String cellPhone) {
        // 1.取当前登录用户：网关透传的 user-info 由 tj-common 的 UserContextFilter 写入 ThreadLocal。
        //   不从入参取 id —— 那等于允许改别人的手机号（越权）。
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
        // 3.唯一性校验：号码被别人占用就拒绝。
        //   user 表在 cell_phone 上没有唯一索引（建表时只有主键），所以这里只能先查一次；
        //   并发下仍有极小概率插进两个相同号码 —— 那是建表时就存在的缺口，不在本次改动范围内。
        long bound = lambdaQuery()
                .eq(User::getCellPhone, cellPhone)
                .ne(User::getId, userId)
                .count();
        if (bound > 0) {
            throw new BadRequestException(PHONE_ALREADY_BOUND);
        }
        // 4.落库：复用 updatePhoneById（它同时把 username 改成手机号 ——
        //   本项目的学生账号 username 就等于手机号，两处必须一起改，否则登录会错位）
        updatePhoneById(userId, cellPhone);
        // 5.★ 这里就是将来补短信验证的位置：接入短信通道后，
        //   在方法开头加一个 code 入参并调 codeService.checkCode(cellPhone, code)，
        //   校验不通过就抛异常。现在只做格式（DTO 的 @Pattern）与占用校验。
    }

    // ==================== gRPC 契约需要的查询 ====================

    @Override
    public Long exchangeUserIdWithPhone(String phone) {
        User user = lambdaQuery().eq(User::getCellPhone, phone).one();
        if (user == null) {
            throw new BadRequestException(USER_ID_NOT_EXISTS);
        }
        return user.getId();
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
        return convertToUserDTO(detailService.queryById(id));
    }

    @Override
    public List<UserDTO> queryUserByIds(List<Long> ids) {
        if (CollUtils.isEmpty(ids)) {
            // 约定：空集合直接返回空列表，让调用方（gRPC/其它服务）无脑遍历，不必判空
            return CollUtils.emptyList();
        }
        // 1.查询列表（user LEFT JOIN user_detail）
        List<UserDetail> list = detailService.queryByIds(ids);
        // 2.转换
        return BeanUtils.copyList(list, UserDTO.class, (d, u) -> u.setType(typeValue(d)));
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
}
