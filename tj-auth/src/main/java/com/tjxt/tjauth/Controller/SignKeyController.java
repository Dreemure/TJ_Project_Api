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
     */
    @Operation(summary = "登记签名公钥")
    @PostMapping
    public SignKeyVO register(@Valid @RequestBody SignKeyRegisterDTO dto) {
        return userSignKeyService.register(currentUserId(), dto);
    }

    /**
     * 查询某个 keyId 的公钥。
     *
     * <p>用途是**运维排查**（"这个 keyId 到底登记了没有、属于谁"），
     * 不参与验签 —— 验签由网关直接查 Redis 缓存，不走 HTTP。</p>
     *
     * <h3>为什么限定为管理端用户（ROLE_STAFF）</h3>
     * <p>返回的公钥本身**不敏感**（它本来就是公开的，服务端拿它只能验签、伪造不了签名），
     * 但这里有两个值得收紧的点：</p>
     * <ol>
     *   <li>响应里的 {@code userId} 构成一条 "keyId → 用户" 的映射；</li>
     *   <li>本接口对"存在"与"不存在"给出**不同响应**，等于把验签侧刻意做的
     *       "不区分密钥不存在与签名错误（防枚举探测）"又开了个口子。</li>
     * </ol>
     * <p>而学员账号在门户上是**自助注册**的 —— 等于任意互联网用户都能拿到这个查询能力，
     * 但"运维排查"本来只该由内部员工做，所以这里收紧到员工（管理端）账号。</p>
     *
     * <p>用的是本项目现成的角色口径，不新增任何权限表数据：网关 / SDK / auth 三方统一由
     * {@code RoleUtils} 把用户类型 1（员工）翻成 {@code ROLE_STAFF}，
     * {@code @PreAuthorize} 在 {@code RoleController} 等处已经在用（{@code @EnableMethodSecurity}
     * 由 SDK 的 {@code UserContextAutoConfiguration} 打开）。</p>
     *
     * <p>⚠️ 注意 keyId 是客户端随机生成的（前端是 {@code k_ + 12 位随机 hex}），
     * 猜不出来也列不出来 —— 也就是说这条限制堵的是"已知 keyId 的人"，不是枚举。</p>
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
     */
    @Operation(summary = "我的签名密钥列表")
    @GetMapping
    public List<SignKeyVO> listMine() {
        return userSignKeyService.listByUser(currentUserId());
    }

    /** 吊销一把密钥（只能吊销自己的） */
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
