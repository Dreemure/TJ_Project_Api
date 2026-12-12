package com.tjxt.tjcommon.Constants;

/**
 * 认证协议常量（跨模块共享）。
 * 职责：作为 auth 服务（签发 token）、gateway（验签 + 透传用户信息）、microservice-sdk（消费用户信息）
 *       三方共同遵守的“线上协议”，避免各模块各自定义字符串导致协议漂移。
 * 使用：静态导入（import static com.tjxt.tjcommon.Constants.AuthConstants.*）或直接引用。
 * 注意：
 *   - 只放跨模块共享的协议常量；auth 服务内部的业务常量（角色代号、权限缓存 key 等）放模块自己的常量类
 *   - token 有效期、issuer 等可配置项走 tj.auth.jwt.* 配置，不在此处定义
 */
public final class AuthConstants {

    private AuthConstants() {
        // 常量类私有构造，防止实例化
    }

    // ==================== 请求头 ====================
    /** 携带 access token 的请求头 */
    public static final String AUTHORIZATION_HEADER = "authorization";
    /** DPoP 证明请求头（RFC 9449）：每个需要证明“持有客户端私钥”的请求都带一个 proof JWT */
    public static final String DPOP_HEADER = "DPoP";
    /** Bearer 前缀：兼容 "Bearer xxx" 写法；本项目前端直接放裸 token，两种都支持 */
    public static final String BEARER_PREFIX = "Bearer ";
    /** 携带 refresh token 的 cookie/请求头（前台） */
    public static final String REFRESH_HEADER = "refresh";
    /** 携带 refresh token 的 cookie/请求头（管理端） */
    public static final String ADMIN_REFRESH_HEADER = "admin-refresh";
    /** 网关验签后注入、下游服务消费的用户信息头，值为 Base64(JSON(LoginUserDTO)) */
    public static final String USER_HEADER = "user-info";
    /** 网关覆盖写入的客户端 IP；客户端携带的同名头会在网关被剥离 */
    public static final String CLIENT_IP_HEADER = "x-client-ip";

    // ==================== JWT 声明 ====================
    /** 用户ID */
    public static final String CLAIM_USER_ID = "userId";
    /** 角色ID */
    public static final String CLAIM_ROLE_ID = "roleId";
    /** 角色代号（如 admin / teacher / student） */
    public static final String CLAIM_ROLE_NAME = "roleName";
    /** 用户类型：1-员工 2-学员 3-老师（对应 LoginUserDTO.type 与 UserType 枚举） */
    public static final String CLAIM_TYPE = "type";
    /** token 类型标记，值为 access / refresh */
    public static final String CLAIM_TOKEN_TYPE = "tokenType";
    /** 登录端类型：admin（管理端）或 user（门户/小程序） */
    public static final String CLAIM_LOGIN_SCOPE = "loginScope";
    /** 服务端会话 ID。管理端 access/refresh token 都会携带 */
    public static final String CLAIM_SESSION_ID = "sessionId";
    /** 令牌绑定（RFC 9449 cnf 声明）：{@code {"jkt":"<客户端公钥指纹>"}}，只有持对应私钥的客户端能用 */
    public static final String CLAIM_CNF = "cnf";
    public static final String CLAIM_AUTHENTICATED_AT = "authenticatedAt";

    /** 权限码声明（角色-权限表派生，方法级鉴权使用）。 */
    public static final String CLAIM_PERMISSIONS = "perm";
    public static final String ACCOUNT_SESSIONS_REVOKED_AT = "auth:account:revoked-at:";
    /** 已消费 refresh token 的短期标记，用于把"重放"和"过期后的普通失效"区分开 */
    public static final String JWT_CONSUMED_KEY_PREFIX = "jwt:consumed:";
    public static final String MP_GATEWAY_ISSUER = "tj-mp-gateway";
    public static final String MP_GATEWAY_AUDIENCE = "tj-gateway";
    /** 登录时是否勾选"记住我" */
    public static final String CLAIM_REMEMBER_ME = "rememberMe";
    /** token 类型：access token */
    public static final String TOKEN_TYPE_ACCESS = "access";
    /** token 类型：refresh token */
    public static final String TOKEN_TYPE_REFRESH = "refresh";
    /** 管理端登录作用域 */
    public static final String LOGIN_SCOPE_ADMIN = "admin";
    /** 门户/小程序登录作用域 */
    public static final String LOGIN_SCOPE_USER = "user";

    // ==================== 角色名 ====================
    /** Spring Security 角色前缀 */
    public static final String ROLE_PREFIX = "ROLE_";
    /** 员工（管理端）角色 */
    public static final String ROLE_STAFF = "ROLE_STAFF";
    /** 学员（前台）角色 */
    public static final String ROLE_STUDENT = "ROLE_STUDENT";
    /** 老师角色 */
    public static final String ROLE_TEACHER = "ROLE_TEACHER";

    // ==================== 权限表（auth 服务写入 / 网关读取） ====================
    /** 权限表 Redis Hash：field = "METHOD:/uri"，value = PrivilegeRoleDTO 的 JSON */
    public static final String AUTH_PRIVILEGE_KEY = "auth:privileges";
    /** 权限表版本号 key：auth 服务每次修改权限后 +1，网关/profile 消费者据此判断是否需要刷新本地缓存 */
    public static final String AUTH_PRIVILEGE_VERSION_KEY = "version";

    // ==================== 管理端会话 ====================
    /** 管理端会话详情 key：auth:admin:session:{sessionId} */
    public static final String AUTH_ADMIN_SESSION_KEY_PREFIX = "auth:admin:session:";
    /** 用户会话索引 key：auth:admin:user-sessions:{userId}，Redis Set 保存 sessionId */
    public static final String AUTH_ADMIN_USER_SESSION_KEY_PREFIX = "auth:admin:user-sessions:";
    /** 门户端用户会话索引 key：auth:portal:user-sessions:{userId}，Redis Set 保存 sessionId */
    public static final String AUTH_PORTAL_USER_SESSION_KEY_PREFIX = "auth:portal:user-sessions:";

    // ==================== 请求签名（服务端↔服务端防篡改） ====================
    /** 调用方标识请求头 */
    public static final String SIGN_APP_ID_HEADER = "x-sign-app-id";
    /** 签名值请求头，值为 Base64(IEEE P1363) 的 ECDSA(SHA-256) 签名 */
    public static final String SIGN_SIGNATURE_HEADER = "x-sign-signature";
    /** 一次性随机串请求头，防重放 */
    public static final String SIGN_NONCE_HEADER = "x-sign-nonce";
    /** 秒级时间戳请求头，配合容差双向校验 */
    public static final String SIGN_TIMESTAMP_HEADER = "x-sign-timestamp";

    // ==================== auth 服务 ====================
    /** auth 服务名（服务发现用） */
    public static final String AUTH_SERVICE_NAME = "auth-service";
    /** auth 服务暴露 JWK 公钥的路径 */
    public static final String JWKS_PATH = "/v2/jwks";
    /** 默认 issuer，需与 auth 服务 tj.auth.jwt.issuer 保持一致 */
    public static final String DEFAULT_ISSUER = "tj-auth";
}
