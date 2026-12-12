package com.tjxt.tjgateway.Config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 校验本地与 Nacos 两份网关的敏感路径规则一致，并钉住"权限码管理写接口"的兜底收紧范围。
 * <p>两份 yaml 是同一份配置的两个副本，集合属性不做跨来源合并：只改一份时另一份不生效，
 * 而且不会报错（详见 docs/authentication.md）。业务侧已把管理写接口切到权限码，
 * 种子把相关 code 授给角色 1/4/5/6/7，网关上必须同步收紧，否则"登录即可访问"。
 */
class GatewaySensitivePathParityTest {

    /** Nacos 那份（相对模块目录）。用 Files 判断存在性：只检出单模块时跳过而不是失败。 */
    private static final Path NACOS_YAML = Path.of("..", "docker", "nacos", "gateway-service.yaml");

    /**
     * 必须由 sensitive-paths 兜底的规则（方法 + 前缀 → 角色）。
     * <p>前 13 条是本次改动前已有的收紧项；后 20 条是业务侧已切权限码、
     * 网关上原先缺失的管理端写接口（message/promotion/data/exam/learning）。
     */
    private static final List<String> REQUIRED_RULES = List.of(
            // 课程管理写操作：员工 + 教师
            "POST /course/v2/courses -> [1,3]",
            "DELETE /course/v2/courses -> [1,3]",
            // 用户管理（含增改）：员工
            "ANY /user/v2/users -> [1,4,5,6,7]",
            // 订单/退款管理端操作：员工
            "GET /trade/v2/order-details -> [1]",
            "PUT /trade/v2/refund-apply/approval -> [1]",
            // 角色、权限、菜单与会话管理：员工
            "ANY /auth/v2/roles -> [1]",
            "ANY /auth/v2/privileges -> [1]",
            "ANY /auth/v2/menus -> [1]",
            "ANY /auth/v2/accounts/admin -> [1]",
            // 媒资删除：员工
            "DELETE /media/v2/files -> [1,4,5,6,7]",
            "DELETE /media/v2/medias -> [1,4,5,6,7]",
            // 支付渠道管理：员工
            "POST /pay/v2/pay-channels -> [1]",
            "PUT /pay/v2/pay-channels -> [1]",
            // message:manage —— 模板/通知任务/短信平台（只收紧写，GET 读接口不动）
            "POST /message/v2/message-templates -> [1,4,5,6,7]",
            "PUT /message/v2/message-templates -> [1,4,5,6,7]",
            "POST /message/v2/notice-templates -> [1,4,5,6,7]",
            "PUT /message/v2/notice-templates -> [1,4,5,6,7]",
            "POST /message/v2/notice-tasks -> [1,4,5,6,7]",
            "PUT /message/v2/notice-tasks -> [1,4,5,6,7]",
            "POST /message/v2/sms-platforms -> [1,4,5,6,7]",
            "PUT /message/v2/sms-platforms -> [1,4,5,6,7]",
            // promotion:manage —— 新建/发券/停发/删除
            "POST /promotion/v2/coupons -> [1,4,5,6,7]",
            "PUT /promotion/v2/coupons -> [1,4,5,6,7]",
            "DELETE /promotion/v2/coupons -> [1,4,5,6,7]",
            // data:manage —— 三个看板 set 写接口
            "PUT /data/v2/data/board -> [1,4,5,6,7]",
            "PUT /data/v2/data/today -> [1,4,5,6,7]",
            "PUT /data/v2/data/top10 -> [1,4,5,6,7]",
            // exam:manage —— 题库增改删（教师角色不授此码）
            "POST /exam/v2/questions -> [1,4,5,6,7]",
            "PUT /exam/v2/questions -> [1,4,5,6,7]",
            "DELETE /exam/v2/questions -> [1,4,5,6,7]",
            // learning:manage —— 问答/回复/笔记隐藏
            "PUT /learning/v2/admin/questions -> [1,4,5,6,7]",
            "PUT /learning/v2/admin/replies -> [1,4,5,6,7]",
            "PUT /learning/v2/admin/notes -> [1,4,5,6,7]");

    @Test
    @DisplayName("application.yaml 与 docker/nacos/gateway-service.yaml 的 sensitive-paths 逐条一致")
    void sensitivePathsMustBeIdentical() throws IOException {
        assumeTrue(Files.exists(NACOS_YAML),
                "找不到 " + NACOS_YAML.toAbsolutePath() + "（可能只检出了单个模块），跳过一致性检查");

        List<String> local = sensitivePathsOf(new ClassPathResource("application.yaml"));
        List<String> nacos = sensitivePathsOf(new FileSystemResource(NACOS_YAML));

        // 顺序也一起比：顺序不同虽然语义相同，但会让"人工 diff 两份文件"变难，
        // 而人工 diff 正是目前发现这类漂移的唯一手段。
        assertThat(local).as("本地 application.yaml 的 sensitive-paths").isEqualTo(nacos);
        assertThat(local).doesNotHaveDuplicates();
        assertThat(local)
                .as("权限码管理写接口必须由 sensitive-paths 兜底收紧到角色 1/4/5/6/7")
                .containsAll(REQUIRED_RULES);
    }

    /** 用运行时同一个 YAML 解析器 + Binder 把规则读出来（顺带验证语法） */
    private static List<String> sensitivePathsOf(Resource resource) throws IOException {
        List<PropertySource<?>> loaded =
                new YamlPropertySourceLoader().load(resource.getFilename(), resource);
        MutablePropertySources sources = new MutablePropertySources();
        loaded.forEach(sources::addLast);
        List<AuthProperties.SensitivePath> paths = new Binder(ConfigurationPropertySources.from(sources))
                .bind("tj.auth.privilege.sensitive-paths", Bindable.listOf(AuthProperties.SensitivePath.class))
                .orElse(List.of());
        return paths.stream().map(GatewaySensitivePathParityTest::render).collect(Collectors.toList());
    }

    /** 渲染成"方法 路径 -> 角色"，便于断言与失败时直接看出差异。 */
    private static String render(AuthProperties.SensitivePath path) {
        String method = path.getMethod() == null || path.getMethod().isBlank() ? "ANY" : path.getMethod();
        String roles = path.getRoleIds().stream()
                .sorted()
                .map(String::valueOf)
                .collect(Collectors.joining(",", "[", "]"));
        return method + " " + path.getPrefix() + " -> " + roles;
    }
}
