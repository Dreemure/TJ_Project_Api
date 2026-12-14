package com.tjxt.tjuser.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjmicroservice.Model.Dto.User.LoginFormDTO;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import com.tjxt.tjuser.Entity.User;
import com.tjxt.tjuser.Enums.UserStatus;
import com.tjxt.tjuser.Model.Dto.UserFormDTO;
import com.tjxt.tjuser.Model.Vo.UserDetailVO;

import java.util.List;

/**
 * <p>
 * 学员用户表 服务类
 * </p>
 * <p>
 * 面向 {@code user} 账号表：登录校验、密码管理、用户新增/更新。
 * 它同时是 gRPC {@code UserService} 的业务出口 —— 老项目里"按手机号换id""查用户类型"
 * "按id查用户"这几个能力散落在 Controller 中，移植时统一下沉到这里，
 * 让 gRPC 层（以及任何未来的调用方）都不必再自己拼装查询与转换逻辑。
 * </p>
 */
public interface IUserService extends IService<User> {

    // ==================== 登录 ====================

    /**
     * 登录校验，返回登录用户信息。
     *
     * @param loginDTO 登录表单：{@code type=1} 走密码登录，{@code type=2} 走验证码登录
     * @param isStaff  是否是管理端登录（true=员工/老师，false=学生）
     * @return 登录用户信息（userId + roleId）
     */
    LoginUserDTO queryUserDetail(LoginFormDTO loginDTO, boolean isStaff);

    // ==================== 密码 ====================

    /**
     * 把指定用户的密码重置为默认密码。
     *
     * @param userId 用户id
     */
    void resetPassword(Long userId);

    /**
     * 更新用户状态。
     *
     * @param userId 用户ID
     * @param status 目标或查询状态
     */
    void updateUserStatus(Long userId, UserStatus status);

    /**
     * 通过"手机号 + 短信验证码"修改密码（学生端忘记密码/改密）。
     *
     * @param cellPhone 手机号
     * @param code      短信验证码
     * @param password  新密码（明文，内部会加密）
     */
    void updatePasswordByPhone(String cellPhone, String code, String password);

    /**
     * 修改<b>当前登录用户</b>的绑定手机号。
     *
     * <p>与 {@link #updatePhoneById(Long, String)} 的区别：那个是"给指定 id 换号"（管理端语义），
     * 本方法自己从 {@code UserContext} 取当前用户，只允许改自己的 —— 避免越权改别人。</p>
     *
     * <p>目前检查手机号格式和占用状态。验证号码归属需要为本入口增加验证码校验。</p>
     *
     * @param cellPhone 新手机号（格式与唯一性由调用方/实现校验）
     */
    void updateCurrentUserPhone(String cellPhone);

    /**
     * 绑定或修改<b>当前登录用户</b>的邮箱（身份从 {@code UserContext} 取，不接收外部传入 id）。
     *
     * @param email 新邮箱地址（格式已校验，内部按 AES-256-GCM 透明加密落库）
     */
    void updateCurrentUserEmail(String email);

    /**
     * 解绑<b>当前登录用户</b>的邮箱（幂等：当前未绑定邮箱时直接返回不报错）。
     *
     * @param password 可选的当前密码；非空时校验密码正确性作为二次确认
     */
    void unbindCurrentUserEmail(String password);

    // ==================== 当前登录用户 ====================

    /**
     * 查询当前登录用户的个人信息（含角色名称）。
     *
     * @return 用户详情；未登录时返回 null
     */
    UserDetailVO myInfo();

    // ==================== 用户新增/更新 ====================

    /**
     * 新增用户（员工或老师）：写入账号表，并同步写入详情表。
     *
     * @param userDTO 用户信息，{@code type} 必填；员工必须带 {@code roleId}
     * @return 新增用户的id
     */
    Long saveUser(UserDTO userDTO);

    /**
     * 更新用户信息：手机号非空时同步更新账号表，其余字段更新详情表。
     *
     * @param userDTO 用户信息（id 必填）
     */
    void updateUser(UserDTO userDTO);

    /**
     * 更新当前登录用户信息，可同时修改密码。
     *
     * @param userDTO 用户表单，含原始密码与新密码
     */
    void updateUserWithPassword(UserFormDTO userDTO);

    /**
     * 学员注册：校验验证码后写入账号表。
     *
     * @param user  账号信息（手机号、密码、类型）
     * @param code  短信验证码
     */
    void addUserByPhone(User user, String code);

    // ==================== gRPC 契约需要的查询 ====================

    /**
     * 根据手机号查询用户id。
     *
     * @param phone 手机号
     * @return 用户id
     */
    Long exchangeUserIdWithPhone(String phone);

    /**
     * 根据微信 openid 查询账号。
     *
     * @param openid 微信小程序用户标识
     * @return 账号 id；查不到时返回 null
     */
    Long exchangeUserIdWithWxOpenid(String openid);

    /**
     * 将微信 openid 绑定到指定学生账号。
     *
     * @param userId  学生账号 id
     * @param openid  微信小程序用户标识
     * @param unionid 微信开放平台用户标识，可为空
     */
    void bindWxOpenid(Long userId, String openid, String unionid);

    /**
     * 判断手机号是否已经绑定账号。
     *
     * @param phone 手机号
     * @return 满足该校验条件时为 {@code true}
     */
    Boolean checkCellPhone(String phone);

    /**
     * 根据用户id查询用户类型。
     *
     * @param id 用户id
     * @return 用户类型值：1-其他员工，2-普通学员，3-老师
     */
    Integer queryUserType(Long id);

    /**
     * 根据id查询用户信息（账号 + 详情）。
     *
     * @param id 用户id
     * @return 用户信息；查不到时返回 null
     */
    UserDTO queryUserById(Long id);

    /**
     * 根据id集合批量查询用户信息（账号 + 详情）。
     *
     * @param ids 用户id集合
     * @return 用户集合；入参为空时返回空集合，便于调用方直接遍历
     */
    List<UserDTO> queryUserByIds(List<Long> ids);
}
