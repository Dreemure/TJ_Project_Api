package com.tjxt.tjauth.Service;

import com.tjxt.tjauth.Model.Dto.SignKeyRegisterDTO;
import com.tjxt.tjauth.Model.Vo.SignKeyVO;

import java.util.List;

/**
 * 请求签名公开密钥 服务类。
 *
 * <p>对应协议 {@code docs/request-signing.md}。职责只有两件事：
 * <b>登记</b>客户端生成的公钥、<b>按 keyId 查公钥</b>（供网关验签）。
 * 验签本身是纯计算，放在 {@code RequestSignUtils}，不在这里 ——
 * 这样验签逻辑能被单元测试完全覆盖，不需要起 Spring 上下文。</p>
 */
public interface IUserSignKeyService {

    /**
     * 登记（或覆盖）一把签名公钥。
     *
     * <p>同一个 {@code keyId} 重复登记时**覆盖**而不是报错：客户端重装/清缓存后
     * 会用新的密钥对重新生成，若此时 keyId 相同（比如按用户id派生），
     * 报错会让用户永久无法使用签名。覆盖是更合理的行为。</p>
     *
     * @param userId 当前登录用户
     * @param dto    登记参数
     * @return 登记后的密钥信息（不含敏感内容）
     */
    SignKeyVO register(Long userId, SignKeyRegisterDTO dto);

    /**
     * 按密钥标识查询启用中的公钥。
     *
     * @param keyId 密钥标识
     * @return 公钥信息；不存在或已停用返回 null（调用方应按验签失败处理，不要泄露"密钥不存在"与"签名错误"的区别）
     */
    SignKeyVO findByKeyId(String keyId);

    /**
     * 当前用户的密钥列表（供用户自查与运维排查）
     *
     * @param userId 用户ID
     * @return 签到键列表
     */
    List<SignKeyVO> listByUser(Long userId);

    /**
     * 吊销一把密钥（只能吊销自己的）
     *
     * @param userId 用户ID
     * @param keyId 使用的密钥标识
     */
    void revoke(Long userId, String keyId);
}
