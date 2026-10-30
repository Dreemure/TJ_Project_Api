package com.tjxt.tjuser.Service;

/**
 * 短信验证码服务。
 * <p>职责：生成/下发验证码，以及校验验证码是否匹配。</p>
 */
public interface ICodeService {

    /**
     * 给指定手机号发送验证码。
     * <p>同一手机号在有效期内复用已生成的验证码，避免用户连点导致收到多条不同验证码。</p>
     *
     * @param phone 手机号
     */
    void sendVerifyCode(String phone);

    /**
     * 校验验证码。
     *
     * @param phone 手机号
     * @param code  用户提交的验证码
     */
    void verifyCode(String phone, String code);
}
