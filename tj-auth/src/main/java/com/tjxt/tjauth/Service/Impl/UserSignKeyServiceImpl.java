package com.tjxt.tjauth.Service.Impl;

import com.tjxt.tjauth.Constants.AuthErrorInfo;
import com.tjxt.tjauth.Entity.UserSignKey;
import com.tjxt.tjauth.Mapper.UserSignKeyMapper;
import com.tjxt.tjauth.Model.Dto.SignKeyRegisterDTO;
import com.tjxt.tjauth.Model.Vo.SignKeyVO;
import com.tjxt.tjauth.Service.IUserSignKeyService;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.BizIllegalException;
import com.tjxt.tjcommon.Utils.SignKeyCacheKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;

import static com.tjxt.tjauth.Constants.AuthErrorInfo.Code.SIGN_KEY_CONFLICT_CODE;
import static com.tjxt.tjauth.Constants.AuthErrorInfo.Msg.SIGN_ALGORITHM_UNSUPPORTED;
import static com.tjxt.tjauth.Constants.AuthErrorInfo.Msg.SIGN_KEY_CONFLICT;
import static com.tjxt.tjauth.Constants.AuthErrorInfo.Msg.SIGN_KEY_INVALID;
import static com.tjxt.tjauth.Constants.AuthErrorInfo.Msg.SIGN_KEY_NOT_FOUND;

/**
 * 请求签名密钥服务实现。
 *
 * <h3>为什么登记时要校验公钥"真的是 P-256 公钥"</h3>
 * <p>如果不校验，客户端可以上传任意字符串。后果不是"立刻出错"，而是
 * <b>每次验签都在解析阶段抛异常</b> —— 网关侧会变成一种廉价的 DoS：
 * 攻击者登记一堆垃圾公钥，然后不断用它们发请求，让验签路径反复走异常分支。
 * 所以在**登记时**就把关：能解析成 X.509/SPKI 且曲线是 secp256r1 才收。</p>
 *
 * <h3>为什么不在这里验签</h3>
 * <p>验签是纯计算（见 {@code RequestSignUtils}），放这里会让它依赖 Spring 上下文、
 * 难以单测。本类只负责"存取密钥"。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserSignKeyServiceImpl implements IUserSignKeyService {

    /** 当前唯一支持的算法 */
    private static final String ALGORITHM_ES256 = "ES256";

    /** P-256 有限域的位宽（曲线定义性特征，用它判断而不是曲线名，理由见 validateP256PublicKey） */
    private static final int P256_FIELD_SIZE = 256;

    /** 单个用户最多可登记的密钥数：防止无限登记把表撑爆（每台设备一把，10 把足够） */
    private static final int MAX_KEYS_PER_USER = 10;

    /**
     * 公钥在 Redis 中的有效期。
     * <p>比网关侧的本地缓存 TTL（{@code tj.sign.public-key-cache-seconds}）**长**，
     * 这样网关本地缓存过期后回查 Redis 一定能拿到，不会出现"两级缓存同时失效"
     * 导致验签偶发失败。取值 2 倍于网关 TTL 是留出的安全余量。
     */
    private static final Duration PUBLIC_KEY_CACHE_TTL = Duration.ofMinutes(10);

    private final UserSignKeyMapper userSignKeyMapper;
    private final StringRedisTemplate stringRedisTemplate;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public SignKeyVO register(Long userId, SignKeyRegisterDTO dto) {
        // 1. 算法校验：留空按 ES256 处理
        String algorithm = StringUtils.hasText(dto.getAlgorithm()) ? dto.getAlgorithm() : ALGORITHM_ES256;
        if (!ALGORITHM_ES256.equalsIgnoreCase(algorithm)) {
            throw new BadRequestException(AuthErrorInfo.Code.SIGN_ALGORITHM_UNSUPPORTED_CODE,
                    SIGN_ALGORITHM_UNSUPPORTED);
        }

        // 2. 公钥必须能被解析成 P-256 公钥（见类注释：这是防 DoS 的关键一道闸）
        validateP256PublicKey(dto.getPublicKey());

        // 3. keyId 冲突处理：同一个 keyId 属于别人 → 拒绝；属于自己 → 覆盖
        UserSignKey existing = findByKeyIdIncludingDisabled(dto.getKeyId());
        if (existing != null) {
            if (!existing.getUserId().equals(userId)) {
                // 不泄露"这个 keyId 已经被别人用了"这种可用于探测的信息，只给统一提示
                log.warn("签名密钥标识冲突：keyId={}, 既有userId={}, 请求userId={}",
                        dto.getKeyId(), existing.getUserId(), userId);
                throw new BizIllegalException(SIGN_KEY_CONFLICT_CODE, SIGN_KEY_CONFLICT);
            }
            // 自己的密钥：覆盖公钥并重新启用（客户端重装后会用新的密钥对）
            existing.setPublicKey(dto.getPublicKey());
            existing.setAlgorithm(ALGORITHM_ES256);
            existing.setStatus(1);
            existing.setDeleted(0);
            userSignKeyMapper.updateById(existing);
            publishToCache(existing.getKeyId(), existing.getPublicKey());
            return toVO(existing);
        }

        // 4. 数量上限：超出时拒绝而不是静默顶掉旧的 —— 静默顶掉会让用户"莫名其妙无法签名"
        Long count = userSignKeyMapper.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<UserSignKey>()
                        .eq(UserSignKey::getUserId, userId));
        if (count != null && count >= MAX_KEYS_PER_USER) {
            throw new BadRequestException("签名密钥数量已达上限（" + MAX_KEYS_PER_USER + "），请先吊销不用的密钥");
        }

        // 5. 落库
        UserSignKey entity = new UserSignKey()
                .setKeyId(dto.getKeyId())
                .setUserId(userId)
                .setPublicKey(dto.getPublicKey())
                .setAlgorithm(ALGORITHM_ES256)
                .setStatus(1)
                .setDeleted(0);
        userSignKeyMapper.insert(entity);
        publishToCache(entity.getKeyId(), entity.getPublicKey());
        log.info("登记签名密钥成功：userId={}, keyId={}", userId, dto.getKeyId());
        return toVO(entity);
    }

    @Override
    public SignKeyVO findByKeyId(String keyId) {
        if (!StringUtils.hasText(keyId)) {
            return null;
        }
        UserSignKey entity = userSignKeyMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<UserSignKey>()
                        .eq(UserSignKey::getKeyId, keyId)
                        .eq(UserSignKey::getStatus, 1));
        return entity == null ? null : toVO(entity);
    }

    @Override
    public List<SignKeyVO> listByUser(Long userId) {
        List<UserSignKey> list = userSignKeyMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<UserSignKey>()
                        .eq(UserSignKey::getUserId, userId)
                        .orderByDesc(UserSignKey::getCreateTime));
        return list.stream().map(this::toVO).toList();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void revoke(Long userId, String keyId) {
        UserSignKey entity = findByKeyIdIncludingDisabled(keyId);
        // 只能吊销自己的：查不到或不属于自己都给同一个提示，避免探测
        if (entity == null || !entity.getUserId().equals(userId)) {
            throw new BadRequestException(AuthErrorInfo.Code.SIGN_KEY_NOT_FOUND_CODE, SIGN_KEY_NOT_FOUND);
        }
        entity.setStatus(0);
        userSignKeyMapper.updateById(entity);
        // 同步清掉缓存：不清的话网关会用缓存里的旧公钥继续放行，直到 TTL 到期 ——
        // 吊销密钥属于应急动作，"还能用几分钟"是不可接受的
        removeFromCache(keyId);
        log.info("吊销签名密钥：userId={}, keyId={}", userId, keyId);
    }

    /**
     * 把公钥写入 Redis 供网关验签读取。
     *
     * <p>失败只记日志、**不抛异常**：登记动作本身已经落库成功，
     * 因为缓存写失败就让用户"登记失败"是本末倒置。
     * 网关侧取不到公钥时表现为"验签不通过"，用户重试一次即可自愈
     * （重试会再次尝试写缓存）。</p>
     */
    private void publishToCache(String keyId, String publicKey) {
        try {
            stringRedisTemplate.opsForValue().set(
                    SignKeyCacheKeys.publicKey(keyId), publicKey, PUBLIC_KEY_CACHE_TTL);
        } catch (Exception e) {
            log.error("写入签名公钥缓存失败（不影响登记结果，网关侧会验签失败直到重试成功）：keyId={}", keyId, e);
        }
    }

    /** 从缓存移除（吊销时调用） */
    private void removeFromCache(String keyId) {
        try {
            stringRedisTemplate.delete(SignKeyCacheKeys.publicKey(keyId));
        } catch (Exception e) {
            log.error("清除签名公钥缓存失败：keyId={}，需人工确认网关侧是否仍在放行", keyId, e);
        }
    }

    /**
     * 校验公钥能解析为 **P-256** 公钥。
     *
     * <p>流程：Base64url 解码 → {@code X509EncodedKeySpec}（SPKI）→ {@code KeyFactory(EC)} 解析
     * → 检查曲线。</p>
     *
     * <p><b>为什么用"域大小 256 位"而不是曲线名判断</b>：不同 JDK / provider 对 P-256 的
     * {@code Curve.toString()} 不一致（`secp256r1` / `prime256v1` / 带 OID 的写法都有），
     * 按名字比较会在换 JDK 后误判。而"有限域的位宽 = 256"是这条曲线的定义性特征，
     * 稳定且不依赖 provider 的字符串格式。位宽不是 256 说明用了别的曲线（如 P-384 是 384）。</p>
     */
    private void validateP256PublicKey(String base64UrlPublicKey) {
        try {
            byte[] der = Base64.getUrlDecoder().decode(base64UrlPublicKey);
            PublicKey key = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(der));
            if (!(key instanceof ECPublicKey ecKey) || ecKey.getParams() == null) {
                throw new BadRequestException(AuthErrorInfo.Code.SIGN_KEY_INVALID_CODE, SIGN_KEY_INVALID);
            }
            int fieldSize = ecKey.getParams().getCurve().getField().getFieldSize();
            if (fieldSize != P256_FIELD_SIZE) {
                log.warn("公钥曲线不是 P-256：fieldSize={}", fieldSize);
                throw new BadRequestException(AuthErrorInfo.Code.SIGN_KEY_INVALID_CODE, SIGN_KEY_INVALID);
            }
        } catch (BadRequestException e) {
            throw e;
        } catch (Exception e) {
            // 解码失败/不是 SPKI/不是 EC 密钥 —— 对调用方都是"公钥不合法"，不细分
            log.warn("公钥解析失败：{}", e.getMessage());
            throw new BadRequestException(AuthErrorInfo.Code.SIGN_KEY_INVALID_CODE, SIGN_KEY_INVALID);
        }
    }

    /** 按 keyId 查出记录（含已停用的），用于冲突判断与吊销 */
    private UserSignKey findByKeyIdIncludingDisabled(String keyId) {
        return userSignKeyMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<UserSignKey>()
                        .eq(UserSignKey::getKeyId, keyId));
    }

    private SignKeyVO toVO(UserSignKey entity) {
        SignKeyVO vo = new SignKeyVO();
        vo.setKeyId(entity.getKeyId());
        vo.setUserId(entity.getUserId());
        vo.setPublicKey(entity.getPublicKey());
        vo.setAlgorithm(entity.getAlgorithm());
        vo.setStatus(entity.getStatus());
        vo.setLastUsedTime(entity.getLastUsedTime());
        vo.setCreateTime(entity.getCreateTime() != null ? entity.getCreateTime() : LocalDateTime.now());
        return vo;
    }
}
