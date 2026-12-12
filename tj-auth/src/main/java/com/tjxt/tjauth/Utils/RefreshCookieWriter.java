package com.tjxt.tjauth.Utils;

import com.tjxt.tjauth.Config.AuthProperties;
import com.tjxt.tjcommon.Utils.WebUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 写刷新 Cookie：HttpOnly + SameSite=Lax，HTTPS 请求自动加 Secure。
 */
@Component
@RequiredArgsConstructor
public class RefreshCookieWriter {

    private final AuthProperties authProperties;

    /**
     * 写入刷新 Cookie；token 传空串且 maxAge=0 表示清除。
     *
     * @param name   Cookie 名（refresh / admin-refresh）
     * @param token  刷新令牌
     * @param maxAge 有效期（秒）；-1 为浏览器会话级，0 立即失效
     */
    public void write(String name, String token, int maxAge) {
        var response = WebUtils.getResponse();
        if (response != null) {
            response.setHeader("Cache-Control", "no-store");
        }
        WebUtils.cookieBuilder()
                .name(name)
                .value(token)
                .maxAge(maxAge)
                .httpOnly(true)
                .secure(isSecure())
                .sameSite("Lax")
                .build();
    }

    /** 配置强制 Secure，或请求本身是 HTTPS。 */
    private boolean isSecure() {
        return authProperties.getJwt().isCookieSecure() || WebUtils.isHttpsRequest();
    }
}
