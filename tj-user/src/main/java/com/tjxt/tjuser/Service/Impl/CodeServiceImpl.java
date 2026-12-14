package com.tjxt.tjuser.Service.Impl;

import com.tjxt.messagedomain.Enums.SmsTemplate;
import com.tjxt.messagedomain.Model.Dto.SmsInfoDTO;
import com.tjxt.messageapi.Client.AsyncSmsClient;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Security.SensitiveFieldCrypto;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.RandomUtils;
import com.tjxt.tjcommon.Utils.StringUtils;
import com.tjxt.tjuser.Service.ICodeService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

import static com.tjxt.tjcommon.Constants.ErrorInfo.Msg.INVALID_VERIFY_CODE;
import static com.tjxt.tjuser.Constants.UserConstants.USER_VERIFY_CODE_KEY;
import static com.tjxt.tjuser.Constants.UserConstants.USER_VERIFY_CODE_TTL;
import static com.tjxt.tjmicroservice.Constants.SmsConstants.VERIFY_CODE_PARAM_NAME;

/**
 * 短信验证码服务实现。
 * <p>验证码的真身存在 Redis（{@code sms:user:code:phone:<手机号盲索引>}），短信只是投递通道：
 * 校验时只读 Redis，因此即使用户没收到短信、或短信网关抖动，也不会影响校验逻辑的正确性。</p>
 * <p>为什么用 {@link AsyncSmsClient} 而不是 {@code SyncSmsClient}：发验证码是"发出去就好"的场景，
 * 没必要让 HTTP 请求同步等待短信网关；同步失败还会把异常抛回给用户。
 * 这与老项目的行为一致（老项目注入的也是异步短信客户端）。</p>
 *
 * <p><b>【学习项目简化说明 · 生产级短信验证码完整流程（仅作设计注释，未改当前逻辑）】</b></p>
 * <pre>
 * 一、发送前风控（反短信轰炸 / 防盗刷）
 *   1. 参数与场景校验：校验手机号格式（RegexConstants.PHONE_PATTERN）并要求显式传入业务场景 scene
 *      （REGISTER / LOGIN / RESET_PASSWORD / BIND_OLD_PHONE / BIND_NEW_PHONE），不允许所有场景共用同一个码。
 *   2. 人机核验前置：高风险或未登录入口（注册、登录、找回密码）须先校验图形验证码 / 行为滑块 token，
 *      且该 token 一次性消费，未通过直接拒绝发送。
 *   3. 多维频控（Redis 独立 key，避免与验证码 5 分钟 TTL 耦合）：
 *      - 同手机号 + 同场景 60 秒发送冷却：SET sms:cooldown:{scene}:{phoneHash} 1 EX 60 NX（失败返回 429）。
 *      - 同手机号 24 小时发送上限（如 10 次）：INCR sms:limit:phone:{yyyyMMdd}:{phoneHash}，超限拒绝。
 *      - 同客户端 IP 分钟级/日级上限（如 5 次/分、50 次/日）：防脚本遍历手机号刷空短信余额。
 *      - 黑名单 / 异常号段拦截：拦截已知恶意 IP、虚拟/空号段。
 *   4. 场景前置校验（兼顾防账号枚举）：
 *      - 换绑新手机（BIND_NEW_PHONE）：校验新手机号未被其他账号绑定；
 *      - 登录/找回密码：若号码未注册，可静默返回成功或走统一提示，避免暴露注册用户清单。
 *
 * 二、生成、存储与异步投递
 *   5. 验证码生成：生产建议用 SecureRandom 生成 6 位数字（暴力枚举空间 10^6，远高于当前 4 位 10^4）。
 *   6. 按场景隔离存储：
 *      - 主 key：sms:code:{scene}:{phoneHash}（TTL 5 分钟）；
 *      - 重发策略：60 秒冷却过后允许重新生成新码覆盖旧码并重置失败次数，避免用户因首条短信延迟而等满 5 分钟。
 *   7. 初始化错误计数器：DEL sms:fail:{scene}:{phoneHash}，准备限制单码最大试错次数。
 *   8. 异步投递与可观测：通过 MQ / Outbox 发给 message-service，按 scene 匹配不同短信模板与签名，
 *      脱敏记录 phoneHash、scene、网关回执状态与耗时指标（绝不打印明文手机号与验证码）。
 *
 * 三、校验与防暴力破解（verifyCode）
 *   9. 按 scene 拼装 key：校验接口同样显式传入 scene，杜绝「拿登录验证码去过改密/换绑」的跨场景重放。
 *  10. 常量时间比对 + 失败熔断：
 *      - 使用 MessageDigest.isEqual 比对，避免时序侧信道；
 *      - 校验失败则 INCR sms:fail:{scene}:{phoneHash}（与主 key 同 TTL）；连续输错达到上限（如 5 次）
 *        立即 DEL 主 key 与失败计数，强制用户重新获取验证码，防止在 5 分钟 TTL 内穷举。
 *  11. 原子一次性消费：校验通过时用 Redis Lua 脚本完成「GET + 比对 + DEL(code, fail)」，
 *      保证并发请求下同一个验证码只能成功消费一次，彻底消除并发重放窗口。
 * </pre>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CodeServiceImpl implements ICodeService {

    private final StringRedisTemplate stringRedisTemplate;

    private final SensitiveFieldCrypto fieldCrypto;

    /** 异步短信客户端（message-api 提供，经 MQ 投递给消息服务） */
    private final AsyncSmsClient asyncSmsClient;

    @Override
    public void sendVerifyCode(String phone) {
        // [生产流程参考见类注释] 此处当前为学习项目简化版：
        //   - 未接入图形/行为验证码前置校验；
        //   - 未区分业务场景 scene（注册/登录/改密/换绑共用 key）；
        //   - 未拆分 60 秒冷却、单号日上限与 IP 限流，直接复用 5 分钟 TTL 内的旧码；
        //   - 生产应使用 SecureRandom 生成 6 位验证码并按场景选择对应短信模板。
        String key = cacheKey(phone);
        // 1.查看code是否存在
        String code = stringRedisTemplate.opsForValue().get(key);
        if (StringUtils.isBlank(code)) {
            // 2.生成随机验证码
            code = RandomUtils.randomNumbers(4);
            // 3.保存到redis
            stringRedisTemplate.opsForValue().set(key, code, USER_VERIFY_CODE_TTL);
        }
        // 4.发送短信
        log.debug("短信验证码已生成并提交异步发送：phoneHash={}",
                fieldCrypto.blindIndex(phone).substring(0, 12));
        SmsInfoDTO info = new SmsInfoDTO();
        info.setPhones(CollUtils.singletonList(phone));
        info.setTemplateCode(SmsTemplate.VERIFY_CODE.toString());
        Map<String, String> params = new HashMap<>(1);
        params.put(VERIFY_CODE_PARAM_NAME, code);
        info.setTemplateParams(params);
        asyncSmsClient.sendMessage(info);
    }

    @Override
    public void verifyCode(String phone, String code) {
        // [生产流程参考见类注释] 此处当前为学习项目简化版：
        //   - 未按业务场景 scene 隔离 key；
        //   - 未记录单码连续输错次数上限（如 5 次错即作废防穷举）；
        //   - 生产建议用 Redis Lua 脚本将「读取 + 常量时间比对 + 删除」合并为原子操作，避免并发重放。
        String key = cacheKey(phone);
        String cacheCode = stringRedisTemplate.opsForValue().get(key);
        if (!StringUtils.equals(cacheCode, code)) {
            // 验证码错误
            throw new BadRequestException(INVALID_VERIFY_CODE);
        }
        // 校验通过立即删除，改成"一次性验证码"：
        //   1. 防止同一验证码在 TTL 内被重复使用（验证码被重放是短信验证最常见的风险点）；
        //   2. 也防止注册/改密接口被重复提交时拿同一个码反复通过。
        // 代价：同一个码只能成功用一次 —— 前端需保证"一次流程只用一次码"，
        // 若先单独调校验、提交时又调一次校验，第二次会失败。
        stringRedisTemplate.delete(key);
    }

    private String cacheKey(String phone) {
        return USER_VERIFY_CODE_KEY + fieldCrypto.blindIndex(phone);
    }
}
