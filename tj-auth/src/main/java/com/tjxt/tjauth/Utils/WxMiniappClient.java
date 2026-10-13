package com.tjxt.tjauth.Utils;

import com.tjxt.tjauth.Config.WxMiniappProperties;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 微信小程序服务端接口调用（code2session 系列）。
 *
 * <h3>为什么用 RestClient 而不是引 SDK</h3>
 * <p>需要调的只有两个 GET 接口，返回体是扁平的 JSON，引一个 SDK 只为两行请求不划算；
 * {@code RestClient} 是 Spring 6 起的同步客户端，与项目已有的 Spring 栈天然一致
 * （项目其它地方用的是 {@code RestClient}/{@code RestTemplate} 风格，没有额外 WebClient 栈）。
 *
 * <h3>⚠️ 三个容易踩的点</h3>
 * <ol>
 *   <li><b>微信的错误用 HTTP 200 + {@code errcode} 表达</b>，不是 HTTP 4xx/5xx。
 *       所以不能只看状态码，必须解析 {@code errcode} —— 否则会把
 *       "invalid code" 当成成功、拿到 null openid 继续往下走。</li>
 *   <li><b>{@code code} 是一次性的</b>：同一个 code 第二次调用必然失败
 *       （{@code errcode 40163}）。前端重试时要重新 {@code wx.login()}，
 *       这一点要在错误信息里说清楚，否则前端会以为是网络问题一直重试同一个 code。</li>
 *   <li><b>{@code session_key} 不要外传</b>：它是解密敏感数据的密钥。
 *       本类只把它留在服务端（当前流程用不到解密，故只记录不返回）。</li>
 * </ol>
 *
 * <p>参考：<a href="https://developers.weixin.qq.com/miniprogram/dev/OpenApiDoc/user-login/code2Session.html">code2Session</a>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WxMiniappClient {

    private final WxMiniappProperties properties;

    private final RestClient restClient = RestClient.create();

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
     * <p>注意：新版接口（{@code /wxa/business/getuserphonenumber}）是 **POST + access_token**，
     * 与 code2session 的 GET 不同。access_token 需要另行获取与缓存，
     * 本方法目前**只做参数校验并给出明确提示**，等接入 access_token 缓存后再补全实现 ——
     * 不写一个"看起来能用但实际必失败"的实现。
     *
     * @param phoneCode {@code getPhoneNumber} 回调返回的 code
     * @throws BadRequestException 未配置凭据或尚未接入
     */
    public String exchangePhone(String phoneCode) {
        requireConfigured();
        if (phoneCode == null || phoneCode.isBlank()) {
            throw new BadRequestException("缺少手机号授权 code");
        }
        throw new BadRequestException(
                "手机号解密尚未接入：需要先实现 access_token 获取与缓存"
                        + "（POST /wxa/business/getuserphonenumber），详见 docs/miniapp-login.md");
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
}
