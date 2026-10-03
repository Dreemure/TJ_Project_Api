package com.tjxt.tjuser.Service.Impl;

import com.tjxt.messagedomain.Enums.SmsTemplate;
import com.tjxt.messagedomain.Model.Dto.SmsInfoDTO;
import com.tjxt.messageapi.Client.AsyncSmsClient;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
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
 * <p>验证码的真身存在 Redis（{@code sms:user:code:phone:<手机号>}），短信只是投递通道：
 * 校验时只读 Redis，因此即使用户没收到短信、或短信网关抖动，也不会影响校验逻辑的正确性。</p>
 * <p>为什么用 {@link AsyncSmsClient} 而不是 {@code SyncSmsClient}：发验证码是"发出去就好"的场景，
 * 没必要让 HTTP 请求同步等待短信网关；同步失败还会把异常抛回给用户。
 * 这与老项目的行为一致（老项目注入的也是异步短信客户端）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CodeServiceImpl implements ICodeService {

    private final StringRedisTemplate stringRedisTemplate;

    /** 异步短信客户端（message-api 提供，经 MQ 投递给消息服务） */
    private final AsyncSmsClient asyncSmsClient;

    @Override
    public void sendVerifyCode(String phone) {
        String key = USER_VERIFY_CODE_KEY + phone;
        // 1.查看code是否存在
        String code = stringRedisTemplate.opsForValue().get(key);
        if (StringUtils.isBlank(code)) {
            // 2.生成随机验证码
            code = RandomUtils.randomNumbers(4);
            // 3.保存到redis
            stringRedisTemplate.opsForValue().set(key, code, USER_VERIFY_CODE_TTL);
        }
        // 4.发送短信
        log.debug("发送短信验证码：{}", code);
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
        String cacheCode = stringRedisTemplate.opsForValue().get(USER_VERIFY_CODE_KEY + phone);
        if (!StringUtils.equals(cacheCode, code)) {
            // 验证码错误
            throw new BadRequestException(INVALID_VERIFY_CODE);
        }
        // 说明：这里与老项目保持一致，校验通过后不删除验证码，验证码在 TTL 到期前可重复使用。
        // 若后续要收紧（一次性验证码），在本行后加 stringRedisTemplate.delete(key) 即可，
        // 但会让"前端重复提交"第二次失败，需要前端配合，故本次移植不做该变更。
    }
}
