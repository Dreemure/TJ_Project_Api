package com.tjxt.tjuser.Constants;

/**
 * 用户服务的业务错误提示常量。
 * <p>职责：集中管理 tj-user 特有的错误文案，避免散落在各 Service 里硬编码；
 * 通用文案（如"验证码错误""请求参数不合法"）统一取
 * {@code com.tjxt.tjcommon.Constants.ErrorInfo.Msg}，不要在本接口里重复定义。</p>
 * <p>为什么用嵌套的 {@code Msg} 子接口：与 {@code ErrorInfo}、{@code Constant} 的写法保持一致，
 * 后续若出现错误码（Code），可平行新增一个子接口而不破坏现有引用。</p>
 */
public interface UserErrorInfo {

    /**
     * 集中定义用户使用的错误提示文案。
     */
    interface Msg {
        /** 用户名/手机号与密码不匹配 */
        String INVALID_UN_OR_PW = "用户登录信息错误";
        /** 用户名与手机号同时为空，无法定位用户 */
        String INVALID_UN = "用户名或手机号不能为空";
        /** 用户类型非法（不在 1/2/3 之内） */
        String INVALID_USER_TYPE = "无效的用户类型";
        /** 手机号在 user 表中不存在 */
        String PHONE_NOT_EXISTS = "手机号不存在";
        /** 登录方式非法（既不是 1-密码登录，也不是 2-验证码登录） */
        String ILLEGAL_LOGIN_TYPE = "无效的登录方式";
        /** 用户id在 user 表中不存在 */
        String USER_ID_NOT_EXISTS = "用户id不存在";

        /** 账户已被冻结，不允许登录 */
        String USER_FROZEN = "账号已冻结";
        /** 注册时该手机号已被占用 */
        String PHONE_ALREADY_EXISTS = "手机号已存在";
        /** 账户状态值非法 */
        String INVALID_USER_STATUS = "用户状态不正确";

        /** 换绑手机号时，该号码已被别的账号占用 */
        String PHONE_ALREADY_BOUND = "该手机号已被其他账号绑定";
        /** 换绑手机号时填的还是当前号码 */
        String PHONE_SAME_AS_CURRENT = "新手机号与当前绑定的一致";
        /** 绑定/修改邮箱时填的还是当前邮箱 */
        String EMAIL_SAME_AS_CURRENT = "新邮箱与当前绑定的一致";
    }
}
