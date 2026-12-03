package com.tjxt.tjauth.Controller;

import com.tjxt.tjauth.Model.Dto.SignKeyRegisterDTO;
import com.tjxt.tjauth.Model.Vo.SignKeyVO;
import com.tjxt.tjauth.Service.IUserSignKeyService;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Utils.UserContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 请求签名公开密钥的管理接口。
 *
 * <p>协议见 {@code docs/request-signing.md}。这几个接口**都要求已登录**
 * （不在网关白名单里）—— 登记公钥必须绑定到"当前这个用户"，
 * 允许匿名登记等于让攻击者可以往密钥表里灌垃圾数据。
 * 其中"按 keyId 查询"那条**还额外要求管理端用户**（{@code ROLE_STAFF}），理由见该方法注释。</p>
 *
 * <p>⚠️ 注意与 `JwkController`（{@code /v2/jwks}）的区别：
 * 那个暴露的是**服务端签发 token 用的**公钥，客户端用它验 token；
 * 这里的 {@code /v2/sign-keys} 存的是**客户端自己的**公钥，服务端用它验请求签名。
 * 两者方向相反，不要混用。</p>
 */
@RestController
@RequestMapping("/v2/sign-keys")
@Tag(name = "请求签名密钥")
@RequiredArgsConstructor
public class SignKeyController {

    private final IUserSignKeyService userSignKeyService;

    /**
     * 登记客户端生成的签名公钥。
     *
     * <p>客户端在首次启动时本地生成 ECDSA P-256 密钥对，私钥留在设备上，
     * 登录后把公钥传到这里。此后所有请求带上签名头，服务端用这把公钥验签。</p>
     * @param dto 提交的签到键register信息
     * @return 签到键
     */
    @Operation(summary = "登记签名公钥")
    @PostMapping
    public SignKeyVO register(@Valid @RequestBody SignKeyRegisterDTO dto) {
        return userSignKeyService.register(currentUserId(), dto);
    }

    /**
     * 员工排查签名公钥的接口，不参与网关验签。
     * <p>限制员工访问，避免向学员暴露 keyId 与用户的关联。
     * @param keyId 使用的密钥标识
     * @return 签到键
     */
    @Operation(summary = "按 keyId 查询公钥（运维排查用，仅管理端用户）")
    @PreAuthorize("hasRole('STAFF')")
    @GetMapping("/{keyId}")
    public SignKeyVO getByKeyId(@PathVariable("keyId") String keyId) {
        SignKeyVO vo = userSignKeyService.findByKeyId(keyId);
        if (vo == null) {
            throw new BadRequestException("签名密钥不存在或已停用");
        }
        return vo;
    }

    /**
     * 当前用户的密钥列表（自查：我有几把密钥、各自的状态与登记时间）。
     *
     * <p>⚠️ 返回的 {@code lastUsedTime} **当前恒为 null**：{@code user_sign_key.last_used_time}
     * 只建了列、**没有任何写入路径**（全仓只有读，见 {@code db/schema.sql} 该列的注释）。
     * 所以"哪把密钥很久没用过了"这个判断**目前做不了**，
     * 别按它写前端逻辑（会把每一把都显示成"从未使用"）。</p>
     * @return 签到键列表
     */
    @Operation(summary = "我的签名密钥列表")
    @GetMapping
    public List<SignKeyVO> listMine() {
        return userSignKeyService.listByUser(currentUserId());
    }

    /**
     * 吊销一把密钥（只能吊销自己的）
     *
     * @param keyId 使用的密钥标识
     */
    @Operation(summary = "吊销签名密钥")
    @DeleteMapping("/{keyId}")
    public void revoke(@PathVariable("keyId") String keyId) {
        userSignKeyService.revoke(currentUserId(), keyId);
    }

    /**
     * 取当前登录用户。
     *
     * <p>登录态由网关校验后通过请求头透传，服务端从 {@link UserContext} 拿 ——
     * 这是本项目各服务的统一做法（见 {@code MenuServiceImpl} 等）。
     * 拿不到说明请求没经过网关或没带 token，属于越权访问，
     * 这里显式抛 401 而不是继续用 null 查库。</p>
     */
    private Long currentUserId() {
        Long userId = UserContext.getUser();
        if (userId == null) {
            throw new BadRequestException("未登录或登录状态已失效");
        }
        return userId;
    }
}
