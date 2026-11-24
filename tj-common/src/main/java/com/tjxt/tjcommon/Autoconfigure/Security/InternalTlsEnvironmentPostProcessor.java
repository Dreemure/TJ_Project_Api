package com.tjxt.tjcommon.Autoconfigure.Security;

import org.apache.commons.logging.Log;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.logging.DeferredLogFactory;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * 启动前决定「内部链路 TLS 是否启用」，把整个仓库的传输加密收敛成一个开关。
 *
 * <h2>为什么需要它</h2>
 * 原来的设计是「配置就位、手开开关」：所有 TLS 开关都写成 {@code ${TJ_TLS_ENABLED:false}}，
 * 想加密就必须手工导出 {@code TJ_TLS_ENABLED=true}。这带来两个现实问题：
 * <ol>
 *   <li>本地/联调环境没人去设这个变量，于是默认永远是明文；</li>
 *   <li>设了但证书没准备好，启动直接炸在「文件不存在」上，看起来像配置写错。</li>
 * </ol>
 * 这里改成 <b>看证书说话</b>：钥匙目录里 CA、证书、私钥三件套齐全就启用 TLS，
 * 缺任何一件就退回明文（并打一行明确的告警）。也就是
 * <b>有证书 = 加密，没证书 = 照旧能跑</b>，同一份代码两种环境都不需要改配置。
 *
 * <h2>三种模式（{@code tj.security.internal-tls.mode} / {@code TJ_TLS_MODE}）</h2>
 * <ul>
 *   <li>{@code auto}（默认）：探测证书文件，有就开、没有就关；</li>
 *   <li>{@code on}：强制开。证书缺失不在这里拦，交给 Spring Boot 报「bundle 读不到」——
 *       错误信息里带具体路径，比在这里提前退出更好排查；</li>
 *   <li>{@code off}：强制关，用于排查「是不是 TLS 造成的」。</li>
 * </ul>
 *
 * <h2>显式开关优先</h2>
 * 只要环境里已经存在 {@code TJ_TLS_ENABLED}（k8s 的 {@code tj-security-secret} 就是这么设的）
 * 或 {@code tj.security.internal-tls.enabled}，本类就<b>只认那个值</b>，不参与探测。
 * 这样已部署环境的行为完全不变，自动探测只作用于「没人设过」的环境（本地、新环境）。
 *
 * <h2>为什么在这里设置具体键，而不是只设一个 TJ_TLS_ENABLED</h2>
 * {@code docker/nacos/shared-spring.yaml} 里的 {@code ${TJ_TLS_ENABLED:false}} 占位符只在
 * <b>Nacos 可用时</b>才存在。本地不启 Nacos（{@code optional:nacos:...} 导入为空）时，
 * 那条链路根本没有 {@code server.ssl}、gRPC TLS 这些键，光设一个环境变量不会让任何东西加密。
 * 因此启用时这里直接补上具体键 —— 不依赖 Nacos 是否在线，本地和集群走同一套逻辑。
 * 键值与 Nacos 里的占位符解析结果一致（同一个 CA/证书/私钥路径、同一个 client-auth 变量）。
 *
 * <h2>刻意不碰的边界</h2>
 * <ul>
 *   <li>管理端口（{@code management.server.*}）保持 HTTP：k8s 的探针是
 *       {@code httpGet :9001/actuator/health/*}，把它也加密等于让 Pod 永远不 Ready；</li>
 *   <li>数据库 / Redis / RabbitMQ / Elasticsearch 的 TLS 是各自客户端的事，不在本类范围；</li>
 *   <li><b>mTLS 是默认档</b>（2026-11 起）：证书齐了就按「要求客户端证书 + 按 CN 授权」运行。
 *       单向 TLS 只能证明线路被加密，证明不了对面是谁 —— 而 gRPC 上的 {@code user-info}
 *       是明文 JSON，这正是必须补上身份的原因。要临时退回只加密，设
 *       {@code TJ_TLS_CLIENT_AUTH=none} 与 {@code TJ_MTLS_ENABLED=false}。</li>
 * </ul>
 *
 * @see com.tjxt.tjgateway.Config.UpstreamTlsConfig 网关到业务服务的 mTLS 客户端
 */
public class InternalTlsEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    /** 开关模式：auto / on / off。 */
    public static final String MODE_PROPERTY = "tj.security.internal-tls.mode";
    /** 钥匙目录（等价于 {@code TJ_TLS_KEY_DIR}）。 */
    public static final String KEY_DIRECTORY_PROPERTY = "tj.security.internal-tls.key-directory";
    /** 显式开关（规范写法），与 {@code TJ_TLS_ENABLED} 等价但更符合 Spring 命名。 */
    public static final String ENABLED_PROPERTY = "tj.security.internal-tls.enabled";

    static final String ENV_ENABLED = "TJ_TLS_ENABLED";
    static final String ENV_KEY_DIRECTORY = "TJ_TLS_KEY_DIR";
    static final String ENV_CA = "TJ_TLS_CA";
    static final String ENV_CERT = "TJ_TLS_CERT";
    static final String ENV_KEY = "TJ_TLS_KEY";
    static final String ENV_TLS_CLIENT_AUTH = "TJ_TLS_CLIENT_AUTH";
    static final String ENV_HTTP_CLIENT_AUTH = "TJ_HTTP_CLIENT_AUTH";
    static final String ENV_MTLS_ENABLED = "TJ_MTLS_ENABLED";

    static final String DEFAULT_KEY_DIRECTORY = "keys";
    /** 仓库自带 PKI 脚本（docker/tls/gen-internal-pki.ps1）的默认输出目录。 */
    static final String DEFAULT_FALLBACK_KEY_DIRECTORY = "docker/tls";
    static final String CA_FILE = "internal-ca.crt";
    static final String BUNDLE_NAME = "internal";

    /** gRPC 客户端通道名（与 docker/nacos/shared-spring.yaml 的通道列表保持一致）。 */
    static final List<String> GRPC_CHANNELS = List.of(
            "auth-service", "user-service", "course-service", "learning-service", "exam-service",
            "promotion-service", "remark-service", "search-service", "trade-service",
            "message-service", "pay-service");

    /** 属性源名，排在系统环境变量之后、application.yaml 之前。 */
    static final String PROPERTY_SOURCE_NAME = "tjInternalTlsProperties";

    private final Log log;

    public InternalTlsEnvironmentPostProcessor(DeferredLogFactory deferredLogFactory) {
        // Spring Boot 的 EnvironmentPostProcessorsFactory 会注入 DeferredLogFactory；
        // 兜底是为了「被别的方式实例化」（例如测试里直接用 SpringFactoriesLoader 加载）不至于 NPE。
        this.log = deferredLogFactory != null
                ? deferredLogFactory.getLog(getClass())
                : org.apache.commons.logging.LogFactory.getLog(getClass());
    }

    @Override
    public int getOrder() {
        // 必须晚于 ConfigDataEnvironmentPostProcessor（最高优先级 +10）：
        // 只有等 application.yaml / Nacos 导入全部就位，才拿得到 spring.application.name 与 TJ_TLS_* 覆盖值。
        return Ordered.LOWEST_PRECEDENCE;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String applicationName = environment.getProperty("spring.application.name");
        Decision decision = decide(
                firstPresent(environment, ENABLED_PROPERTY, ENV_ENABLED),
                firstPresent(environment, MODE_PROPERTY, "TJ_TLS_MODE"),
                firstPresent(environment, KEY_DIRECTORY_PROPERTY, ENV_KEY_DIRECTORY),
                environment.getProperty(ENV_CA),
                environment.getProperty(ENV_CERT),
                environment.getProperty(ENV_KEY),
                applicationName,
                path -> Files.isRegularFile(Paths.get(path)));

        if (!decision.enabled()) {
            // 特意只在 auto 模式打这一行：显式关闭是用户意图，不是需要提示的异常。
            if (decision.mode() == Mode.AUTO) {
                log.info("内部链路 TLS 未启用（" + decision.reason() + "），HTTP/gRPC 保持明文。"
                        + "把 CA、服务证书、私钥放进钥匙目录即可自动加密，详见 docs/internal-tls.md");
            } else {
                log.info("内部链路 TLS 已按 " + MODE_PROPERTY + "=" + decision.mode().id() + " 关闭");
            }
            return;
        }

        Map<String, Object> properties = propertiesFor(decision, applicationName);
        insertSource(environment, properties);
        log.info("内部链路 TLS 已启用（" + decision.reason() + "）："
                + decision.certificatePath() + " 覆盖 HTTP / gRPC / 网关下游"
                + (isPublicEntry(applicationName)
                        ? "；本服务是公网入口，入站不要求客户端证书，对下游使用 mTLS"
                        : "；mTLS 已启用（gRPC 强制客户端证书 + 调用方 CN 授权）"));
    }

    /**
     * 纯函数形式的判定，便于单测覆盖 auto/on/off 与「缺哪一件」的全部组合。
     *
     * @param explicitEnabled 环境里已存在的显式开关（null 表示没设过）
     * @param mode            raw 模式字符串
     * @param keyDirectory    raw 钥匙目录
     * @param rawCa           raw CA 路径（可含 {@code file:} 前缀）
     * @param rawCert         raw 服务证书路径
     * @param rawKey          raw 私钥路径
     * @param applicationName spring.application.name（决定默认证书文件名）
     * @param fileExists      文件存在性判断（测试注入）
     */
    static Decision decide(String explicitEnabled,
                           String mode,
                           String keyDirectory,
                           String rawCa,
                           String rawCert,
                           String rawKey,
                           String applicationName,
                           Predicate<String> fileExists) {
        boolean explicit = explicitEnabled != null && !explicitEnabled.isBlank();

        // 显式开关优先：true/false 就是最终结论，不探测。这样 k8s 里 TJ_TLS_ENABLED=true
        // 的部署路径与改造前完全一致（包括它下面的 client-auth=require）。
        if (explicit) {
            Mode explicitMode = Mode.fromValue(explicitEnabled, Mode.ON);
            if (explicitMode == Mode.OFF) {
                return Decision.disabled(Mode.OFF, "显式开关为 " + explicitEnabled);
            }
            CertPaths paths = forcedPaths(directories(keyDirectory), rawCa, rawCert, rawKey,
                    applicationName, fileExists);
            return Decision.enabled(Mode.ON, "显式开关为 " + explicitEnabled, paths.ca(), paths.cert(), paths.key());
        }

        Mode resolvedMode = Mode.fromValue(mode, Mode.AUTO);

        if (resolvedMode == Mode.OFF) {
            return Decision.disabled(Mode.OFF, "模式为 off");
        }

        List<String> directories = directories(keyDirectory);
        if (resolvedMode == Mode.ON) {
            CertPaths paths = forcedPaths(directories, rawCa, rawCert, rawKey, applicationName, fileExists);
            return Decision.enabled(Mode.ON, "模式为 on", paths.ca(), paths.cert(), paths.key());
        }

        // auto：只有三件套齐全才敢开。少一件时开了一半比不开更难排查
        // （典型症状：服务端 TLS 起来了，客户端还是明文，报 SSLHandshakeException）。
        if (applicationName == null || applicationName.isBlank()) {
            return Decision.disabled(Mode.AUTO, "没有 spring.application.name，无法推断证书文件名");
        }

        // 钥匙目录支持「默认位置 + 仓库自带产出目录」两级：docker/tls 正是
        // docker/tls/gen-internal-pki.ps1 的默认输出，本地跑服务时不必再设路径变量。
        for (String directory : directories) {
            CertPaths paths = paths(directory, rawCa, rawCert, rawKey, applicationName);
            if (fileExists.test(paths.ca()) && fileExists.test(paths.cert()) && fileExists.test(paths.key())) {
                return Decision.enabled(Mode.AUTO, "探测到完整证书三件套（" + directory + "）",
                        paths.ca(), paths.cert(), paths.key());
            }
        }

        CertPaths first = paths(directories.get(0), rawCa, rawCert, rawKey, applicationName);
        return Decision.disabled(Mode.AUTO, "在 " + String.join(" / ", directories) + " 下缺少"
                + missing(first, fileExists)
                + "（已找过 " + first.ca() + "、" + first.cert() + "、" + first.key() + "）");
    }

    /** 默认钥匙目录：先找约定的 {@code keys/}，再找仓库自带 PKI 脚本的产物目录 {@code docker/tls/}。 */
    private static List<String> directories(String keyDirectory) {
        if (keyDirectory != null && !keyDirectory.isBlank()) {
            return List.of(keyDirectory);
        }
        return List.of(DEFAULT_KEY_DIRECTORY, DEFAULT_FALLBACK_KEY_DIRECTORY);
    }

    /**
     * 强制开启（显式开关 / mode=on）时用：证书齐的那一级目录优先，都不齐就用第一级。
     *
     * <p>不在探测阶段拦「文件不存在」—— 让 Spring Boot 自己报，错误信息里带具体路径，
     * 比在这里提前退出更容易看出到底缺什么。
     */
    private static CertPaths forcedPaths(List<String> directories, String rawCa, String rawCert,
                                         String rawKey, String applicationName,
                                         Predicate<String> fileExists) {
        for (String directory : directories) {
            CertPaths candidate = paths(directory, rawCa, rawCert, rawKey, applicationName);
            if (fileExists.test(candidate.ca())
                    && fileExists.test(candidate.cert())
                    && fileExists.test(candidate.key())) {
                return candidate;
            }
        }
        return paths(directories.get(0), rawCa, rawCert, rawKey, applicationName);
    }

    /** 缺哪一件——告警里直接说人话，省得对方逐个 ls。 */
    private static String missing(CertPaths paths, Predicate<String> fileExists) {
        List<String> missing = new java.util.ArrayList<>();
        if (!fileExists.test(paths.ca())) {
            missing.add("CA");
        }
        if (!fileExists.test(paths.cert())) {
            missing.add("服务证书");
        }
        if (!fileExists.test(paths.key())) {
            missing.add("私钥");
        }
        return String.join(" / ", missing) + " 文件";
    }

    private static CertPaths paths(String keyDirectory,
                                   String rawCa,
                                   String rawCert,
                                   String rawKey,
                                   String applicationName) {
        String directory = keyDirectory == null || keyDirectory.isBlank()
                ? DEFAULT_KEY_DIRECTORY
                : keyDirectory;
        String name = applicationName == null ? "" : applicationName;
        String ca = rawCa != null && !rawCa.isBlank()
                ? normalize(rawCa)
                : join(directory, CA_FILE);
        String cert = rawCert != null && !rawCert.isBlank()
                ? normalize(rawCert)
                : join(directory, name + ".crt");
        String key = rawKey != null && !rawKey.isBlank()
                ? normalize(rawKey)
                : join(directory, name + ".key");
        return new CertPaths(ca, cert, key);
    }

    /** 去掉 {@code file:} / {@code file://} 前缀，统一成文件系统路径再交给存在性判断。 */
    static String normalize(String location) {
        String value = location.trim();
        if (value.regionMatches(true, 0, "file://", 0, 7)) {
            return value.substring(7);
        }
        if (value.regionMatches(true, 0, "file:", 0, 5)) {
            return value.substring(5);
        }
        return value;
    }

    private static String join(String directory, String file) {
        Path path = Paths.get(directory, file);
        return path.toString();
    }

    /**
     * 把最终路径与开关翻译成 Spring 的配置键。
     *
     * <p>这里用的是「启用时才写」的策略：TLS 关着的时候一个键都不写，
     * 应用行为与改造前逐字节相同（包括那些把 bundle 当可选资源的自动配置）。
     *
     * <h2>默认档位：mTLS，而不是「只加密」</h2>
     * 单向 TLS 只保证线路被加密，不保证对面是谁 —— 而本项目 gRPC 上的 {@code user-info}
     * 头是明文 JSON，谁都能自称任意用户。所以「证书齐了就开」这个默认档必须把**身份**一起带上：
     * <ul>
     *   <li>gRPC 服务端 {@code client-auth=require}：没有客户端证书直接握手失败；</li>
     *   <li>HTTP 业务端口 {@code client-auth=want} + 应用层
     *       {@code MtlsCallerVerificationFilter} 按证书 CN 授权（默认只放行 gateway-service）；</li>
     *   <li>{@code want} 而不是 {@code need}：探针与运维端口转发不能带证书，
     *       身份校验交给应用层过滤器（它对 {@code /actuator/**} 有豁免）。</li>
     * </ul>
     *
     * <p><b>唯一的例外是网关自己</b>：它是公网/浏览器入口，浏览器拿不到客户端证书，
     * 对入站流量要求证书会让所有前端（含 mp-api）直接连不上，所以固定 {@code none}。
     * 网关对下游仍然是 mTLS（{@code gw.upstream-tls}）。
     */
    static Map<String, Object> propertiesFor(Decision decision, String applicationName) {
        Map<String, Object> map = new LinkedHashMap<>();
        String bundle = "spring.ssl.bundle.pem." + BUNDLE_NAME;
        boolean publicEntry = isPublicEntry(applicationName);

        // 占位符链路（Nacos 里的 ${TJ_TLS_ENABLED:false}）也要能看到 true，
        // 否则 Nacos 那几行占位符解析成 false，会把下面 server.ssl.enabled 等具体键覆盖掉。
        map.put(ENV_ENABLED, "true");

        map.put(bundle + ".keystore.certificate", toUri(decision.certificatePath()));
        map.put(bundle + ".keystore.private-key", toUri(decision.privateKeyPath()));
        map.put(bundle + ".truststore.certificate", toUri(decision.caPath()));

        // HTTP 服务端：业务端口（网关路由 /auth/** 等走这里）
        map.put("server.ssl.enabled", "true");
        map.put("server.ssl.bundle", BUNDLE_NAME);
        map.put("server.ssl.client-auth", publicEntry
                ? "${" + ENV_HTTP_CLIENT_AUTH + ":none}"
                : "${" + ENV_HTTP_CLIENT_AUTH + ":want}");

        // 管理端口保持明文：k8s 探针是 httpGet :9001/actuator/health/*
        map.put("management.server.ssl.enabled", "false");

        // gRPC 服务端：默认强制客户端证书（mTLS）。服务之间都走 bundle，天然都带证书。
        map.put("spring.grpc.server.ssl.enabled", "true");
        map.put("spring.grpc.server.ssl.bundle", BUNDLE_NAME);
        map.put("spring.grpc.server.ssl.client-auth", "${" + ENV_TLS_CLIENT_AUTH + ":require}");

        // 应用层调用方授权：按客户端证书的 CN 判断「谁能调我」。
        // 只靠 TLS 的 require 只能证明"对面有证书"，证明不了"对面是哪个服务"。
        map.put("tj.mtls.enabled", "${" + ENV_MTLS_ENABLED + ":true}");

        // Nacos 注册：secure=true 会让实例带上 metadata secure=true，
        // 网关的 ReactiveLoadBalancerClientFilter 据此把 lb:// 解析成 https://
        // （spring-cloud-gateway 5.0.3 源码：overrideScheme = instance.isSecure() ? "https" : "http"）
        map.put("spring.cloud.nacos.discovery.secure", "true");

        // 网关 → 业务服务的下游 TLS（UpstreamTlsConfig 在 enabled=true 时才建 Netty SslContext）
        map.put("gw.upstream-tls.enabled", "true");
        map.put("gw.upstream-tls.ca", toUri(decision.caPath()));
        map.put("gw.upstream-tls.client-certificate", toUri(decision.certificatePath()));
        map.put("gw.upstream-tls.client-key", toUri(decision.privateKeyPath()));

        // 把解析后的真实路径公开出来：证书到期监控（TlsCertificateMonitor）要读它，
        // 排查时也能从 /actuator/env 直接看到「这次到底用了哪张证书」。
        map.put("tj.security.internal-tls.certificate-path", decision.certificatePath());
        map.put("tj.security.internal-tls.ca-path", decision.caPath());

        return map;
    }

    /** 网关是浏览器/小程序的入口，不能对入站流量要求客户端证书。 */
    private static boolean isPublicEntry(String applicationName) {
        return "gateway-service".equals(applicationName);
    }

    /**
     * 数据面加密的证书绑定，按开关决定是否写入。
     *
     * <p>三个开关互相独立：{@code TJ_DATA_PLANE_TLS} 一次打开全部，
     * 也可以用 {@code TJ_REDIS_SSL_ENABLED} / {@code TJ_RABBITMQ_SSL_ENABLED} 单独控制。
     * 没打开时不写任何 bundle —— 这是"默认明文"这个档位能成立的关键。
     */
    private static void applyDataPlaneBundles(Map<String, Object> map, ConfigurableEnvironment environment) {
        boolean dataPlane = flag(environment, "TJ_DATA_PLANE_TLS");
        if (dataPlane || flag(environment, "TJ_REDIS_SSL_ENABLED")) {
            map.put("spring.data.redis.ssl.bundle", BUNDLE_NAME);
        }
        if (dataPlane || flag(environment, "TJ_RABBITMQ_SSL_ENABLED")) {
            // 注意：这个键存在 = 强制 TLS，与 ssl.enabled 无关（见上面的注释）
            map.put("spring.rabbitmq.ssl.bundle", BUNDLE_NAME);
        }
        if (dataPlane) {
            map.put("spring.elasticsearch.ssl.bundle", BUNDLE_NAME);
        }
    }

    private static boolean flag(Environment environment, String key) {
        return Boolean.parseBoolean(String.valueOf(environment.getProperty(key, "false")).trim());
    }

    /**
     * gRPC 客户端通道的 SSL 键需要按通道逐个写。
     *
     * <p>单独拆出来是因为它依赖 {@code spring.grpc.client.channel.<通道>.target} 是否存在：
     * 给一个没有 target 的通道打开 ssl 会让 spring-grpc 在创建通道时报「找不到地址」，
     * 而这些错误看起来和 TLS 毫无关系。只有配置里真的声明了 target 的通道才动。
     */
    static void putGrpcClientProperties(Map<String, Object> map, ConfigurableEnvironment environment) {
        for (String channel : GRPC_CHANNELS) {
            String prefix = "spring.grpc.client.channel." + channel;
            if (environment.getProperty(prefix + ".target") == null) {
                continue;
            }
            map.put(prefix + ".ssl.enabled", "true");
            map.put(prefix + ".ssl.bundle", BUNDLE_NAME);
        }
    }

    private static void insertSource(ConfigurableEnvironment environment, Map<String, Object> properties) {
        // 数据面（Redis / RabbitMQ / ES）的证书绑定跟着开关走，见 applyDataPlaneBundles 的注释
        applyDataPlaneBundles(properties, environment);
        putGrpcClientProperties(properties, environment);
        MapPropertySource source = new MapPropertySource(PROPERTY_SOURCE_NAME, properties);
        MutablePropertySources sources = environment.getPropertySources();
        // 排在系统环境变量之后：命令行/环境变量的显式覆盖仍然赢，但这里要比
        // application.yaml 与 Nacos 导入的配置源更靠前，才能让「自动探测」真正生效。
        if (sources.contains("systemEnvironment")) {
            sources.addAfter("systemEnvironment", source);
        } else {
            sources.addFirst(source);
        }
    }

    private static String toUri(String file) {
        return Paths.get(file).toAbsolutePath().normalize().toUri().toString();
    }

    private static String firstPresent(ConfigurableEnvironment environment, String... keys) {
        for (String key : keys) {
            String value = environment.getProperty(key);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    /** 开关模式。 */
    enum Mode {
        AUTO("auto"), ON("on"), OFF("off");

        private final String id;

        Mode(String id) {
            this.id = id;
        }

        String id() {
            return id;
        }

        static Mode fromValue(String value, Mode fallback) {
            if (value == null || value.isBlank()) {
                return fallback;
            }
            return switch (value.trim().toLowerCase(Locale.ROOT)) {
                case "auto" -> AUTO;
                case "off", "false", "disable", "disabled" -> OFF;
                case "on", "true", "enable", "enabled" -> ON;
                // 认不出的值按「开」处理：TJ_TLS_ENABLED 的历史取值是布尔，
                // 传了奇怪的东西时宁可加密（安全默认），也不要悄悄退回明文。
                default -> ON;
            };
        }
    }

    /** 探测结果：是否启用 + 三个解析后的路径 + 一句人话原因。 */
    record Decision(boolean enabled, Mode mode, String reason,
                    String caPath, String certificatePath, String privateKeyPath) {

        static Decision enabled(Mode mode, String reason, String ca, String cert, String key) {
            return new Decision(true, mode, reason, ca, cert, key);
        }

        static Decision disabled(Mode mode, String reason) {
            return new Decision(false, mode, reason, null, null, null);
        }
    }

    private record CertPaths(String ca, String cert, String key) {
    }
}
