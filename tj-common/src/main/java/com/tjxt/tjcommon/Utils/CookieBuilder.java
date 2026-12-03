package com.tjxt.tjcommon.Utils;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletResponse;
import lombok.Data;
import lombok.experimental.Accessors;
import lombok.extern.slf4j.Slf4j;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * Cookie 构建器。
 * 链式构建 Cookie，对值进行 UTF-8 URL 编码并写入响应。
 * 默认使用浏览器访问的主机，反向代理可以使用与该主机不同的内部服务名。
 */
@Slf4j
@Data
@Accessors(chain = true, fluent = true)
public class CookieBuilder {

    private Charset charset = StandardCharsets.UTF_8;
    private int maxAge = -1;
    private String path = "/";
    private boolean httpOnly;
    private boolean secure;
    private String sameSite;
    private String name;
    private String value;
    private String domain;
    private final HttpServletResponse response;

    /**
     * 初始化Cookie构建器所需的依赖与配置。
     *
     * @param response 当前 HTTP 响应，用于设置响应头或 Cookie
     */
    public CookieBuilder(HttpServletResponse response) {
        this.response = response;
    }

    /**
     * 构建cookie，会对cookie值用UTF-8做URL编码，避免中文乱码
     */
    public void build(){
        if (response == null) {
            log.error("response为null，无法写入cookie");
            return;
        }
        Cookie cookie = new Cookie(name, URLEncoder.encode(value, charset));
        if (StringUtils.isNotBlank(domain)) {
            cookie.setDomain(domain);
        }
        cookie.setHttpOnly(httpOnly);
        cookie.setSecure(secure);
        if (StringUtils.isNotBlank(sameSite)) {
            cookie.setAttribute("SameSite", sameSite);
        }
        cookie.setMaxAge(maxAge);
        cookie.setPath(path);
        log.debug("生成 Cookie {}，domain={}，maxAge={}，path={}，httpOnly={}",
                name, domain, maxAge, path, httpOnly);
        response.addCookie(cookie);
    }

    /**
     * 利用UTF-8对cookie值解码，避免中文乱码问题
     * @param cookieValue cookie原始值
     * @return 解码后的值
     */
    public String decode(String cookieValue){
        return URLDecoder.decode(cookieValue, charset);
    }
}
