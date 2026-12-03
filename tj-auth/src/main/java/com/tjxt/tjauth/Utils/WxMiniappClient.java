package com.tjxt.tjauth.Utils;

import com.tjxt.tjauth.Config.WxMiniappProperties;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

/**
 * 调用微信 code2session 和手机号接口，解析 HTTP 200 响应中的业务错误码。
 * <p>code 只能使用一次；session_key 仅留在服务端。
 *
 * @author Dream
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WxMiniappClient {

    private final WxMiniappProperties properties;

    private final RestClient restClient = RestClient.create();

    private volatile String accessToken;
    private volatile long accessTokenExpiresAt;

    /**
     * code2session：用登录 code 换 openid。
     *
     * @param code {@code wx.login()} 返回的 code
     * @return 包含 openid 的结果
     * @throws BadRequestException 未配置凭据、网络异常、或微信返回错误码
     */
    public WxSession exchangeCode(String code) {
        requireConfigured();
        if (code == null || code.isBlank()) {
            throw new BadRequestException("缺少微信登录 code");
        }

        WxSession session = request(properties.getCode2SessionUrl(), code);
        if (session.getOpenid() == null || session.getOpenid().isBlank()) {
            // 正常响应必然带 openid；走到这里说明返回体结构与预期不符
            throw new BadRequestException("微信未返回 openid，请稍后重试");
        }
        return session;
    }

    /**
     * 用手机号 code 换取手机号。
     *
     * <p>新版接口是 POST + access_token。access_token 在服务端按过期时间缓存，
     * 不把凭证返回给客户端，也不把手机号授权 code 写入日志。
     *
     * @param phoneCode {@code getPhoneNumber} 回调返回的 code
     * @throws BadRequestException 未配置凭据、微信返回错误或网络请求失败
     * @return 生成或查询得到的手机号文本
     */
    public String exchangePhone(String phoneCode) {
        requireConfigured();
        if (phoneCode == null || phoneCode.isBlank()) {
            throw new BadRequestException("缺少手机号授权 code");
        }
        String token = getAccessToken();
        try {
            WxPhoneResponse response = restClient.post()
                    .uri(properties.getPhoneNumberUrl() + "?access_token={token}", token)
                    .body(Map.of("code", phoneCode))
                    .retrieve()
                    .body(WxPhoneResponse.class);
            if (response == null) {
                throw new BadRequestException("微信未返回手机号信息，请稍后重试");
            }
            response.throwIfFailed();
            if (response.getPhoneInfo() == null
                    || response.getPhoneInfo().getPhoneNumber() == null
                    || response.getPhoneInfo().getPhoneNumber().isBlank()) {
                throw new BadRequestException("微信未返回手机号，请重新授权");
            }
            return response.getPhoneInfo().getPhoneNumber();
        } catch (BadRequestException e) {
            throw e;
        } catch (Exception e) {
            throw new BadRequestException("微信手机号接口暂时不可用，请稍后重试");
        }
    }

    /** 获取并缓存微信 access_token，提前 60 秒刷新避免边界过期。 */
    private synchronized String getAccessToken() {
        long now = System.currentTimeMillis();
        if (accessToken != null && now < accessTokenExpiresAt) {
            return accessToken;
        }
        try {
            WxAccessTokenResponse response = restClient.get()
                    .uri(properties.getAccessTokenUrl()
                            + "?grant_type=client_credential&appid={appid}&secret={secret}",
                            properties.getAppid(), properties.getAppSecret())
                    .retrieve()
                    .body(WxAccessTokenResponse.class);
            if (response == null) {
                throw new BadRequestException("微信未返回 access_token");
            }
            response.throwIfFailed();
            if (response.getAccessToken() == null || response.getAccessToken().isBlank()) {
                throw new BadRequestException("微信未返回 access_token");
            }
            accessToken = response.getAccessToken();
            long expiresIn = Math.max(120, response.getExpiresIn());
            accessTokenExpiresAt = now + (expiresIn - 60) * 1000L;
            return accessToken;
        } catch (BadRequestException e) {
            throw e;
        } catch (Exception e) {
            throw new BadRequestException("微信 access_token 获取失败，请稍后重试");
        }
    }

    /**
     * 未配置凭据时给出**说得清**的错误，而不是带着空 appid 去调微信、
     * 让调用方收到一个看不懂的 {@code errcode 40013}。
     */
    private void requireConfigured() {
        if (!properties.isConfigured()) {
            throw new BadRequestException(
                    "服务端未配置微信小程序凭据（tj.wx.miniapp.appid / app-secret），"
                            + "请在 Nacos 的 auth-service.yaml 中配置后再试");
        }
    }

    /** 发请求并解析微信的 errcode 约定 */
    private WxSession request(String url, String code) {
        try {
            WxSession response = restClient.get()
                    .uri(url + "?appid={appid}&secret={secret}&js_code={code}&grant_type=authorization_code",
                            properties.getAppid(), properties.getAppSecret(), code)
                    .retrieve()
                    .body(WxSession.class);

            if (response == null) {
                throw new BadRequestException("微信接口无响应，请稍后重试");
            }
            // 微信用 errcode 表达失败（HTTP 仍是 200），必须显式判断
            if (response.getErrcode() != null && response.getErrcode() != 0) {
                log.warn("微信接口返回错误：errcode={}, errmsg={}", response.getErrcode(), response.getErrmsg());
                throw new BadRequestException(describeError(response.getErrcode(), response.getErrmsg()));
            }
            return response;
        } catch (BadRequestException e) {
            throw e;
        } catch (Exception e) {
            // 网络层异常：不能把异常栈抛给前端，转成可读提示并保留日志
            log.error("调用微信接口失败：url={}", url, e);
            throw new BadRequestException("连接微信服务失败，请稍后重试");
        }
    }

    /**
     * 把微信错误码翻译成**能指导用户下一步动作**的提示。
     *
     * <p>只覆盖会真实遇到的几个；未知错误码原样带上 errmsg，便于排查。
     */
    private String describeError(Integer errcode, String errmsg) {
        return switch (errcode) {
            case 40013 -> "服务端配置的 AppID 无效，请检查 tj.wx.miniapp.appid";
            case 40125 -> "服务端配置的 AppSecret 无效，请检查 tj.wx.miniapp.app-secret";
            case 40029 -> "微信登录 code 无效，请重新点击登录";
            case 40163 -> "微信登录 code 已被使用过，请重新点击登录"; // code 一次性，重试必须重新 wx.login
            case 45011 -> "操作过于频繁，请稍后再试";
            case -1 -> "微信服务繁忙，请稍后重试";
            default -> "微信登录失败：" + (errmsg == null ? "未知错误 " + errcode : errmsg);
        };
    }

    /**
     * code2session 的响应体。
     *
     * <p>字段名与微信返回的 JSON 一致（{@code errcode} / {@code errmsg} / {@code openid} /
     * {@code session_key} / {@code unionid}），Lombok 生成的 setter 足以让 Jackson 反序列化 ——
     * <b>不要</b>改成驼峰名，那样会解析不到值。
     */
    @Data
    public static class WxSession {
        private Integer errcode;
        private String errmsg;
        /** 用户唯一标识（同一小程序内唯一） */
        private String openid;
        /**
         * 会话密钥。
         * <p>⚠️ 用 {@code @JsonIgnore} 语义上不该外传，但这里保留字段只为将来解密用；
         * 本类的调用方不会把它放进响应体。
         */
        private String session_key;
        /** 开放平台唯一标识（小程序已绑定开放平台时才有） */
        private String unionid;
    }

    /**
     * 承载微信接口返回的访问令牌和错误信息。
     */
    @Data
    public static class WxAccessTokenResponse {
        private String access_token;
        private int expires_in;
        private Integer errcode;
        private String errmsg;

        public String getAccessToken() {
            return access_token;
        }

        public int getExpiresIn() {
            return expires_in;
        }

        void throwIfFailed() {
            if (errcode != null && errcode != 0) {
                throw new BadRequestException("微信 access_token 获取失败：" + errcode);
            }
        }
    }

    /**
     * 承载微信手机号接口返回的结果。
     */
    @Data
    public static class WxPhoneResponse {
        private Integer errcode;
        private String errmsg;
        private PhoneInfo phone_info;

        public PhoneInfo getPhoneInfo() {
            return phone_info;
        }

        void throwIfFailed() {
            if (errcode != null && errcode != 0) {
                throw new BadRequestException("微信手机号获取失败：" + errcode);
            }
        }
    }

    /**
     * 承载微信手机号接口响应中的号码信息。
     */
    @Data
    public static class PhoneInfo {
        private String phoneNumber;
        private String purePhoneNumber;
        private String countryCode;
    }
}
