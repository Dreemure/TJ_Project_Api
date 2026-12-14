package com.tjxt.tjgateway.Auth;

import com.tjxt.tjcommon.Constants.AuthConstants;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjgateway.Config.AuthProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.server.authorization.AuthorizationContext;
import reactor.core.publisher.Mono;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 敏感路径默认规则：权限表未配置时，管理类路径也要按角色收紧。
 */
class PrivilegeAuthorizationManagerTest {

    private static final long STAFF_ROLE = 1L;

    private static final long STUDENT_ROLE = 2L;

    private static final long TEACHER_ROLE = 3L;

    private PrivilegeAuthorizationManager manager;

    @BeforeEach
    void setUp() {
        AuthProperties properties = new AuthProperties();
        AuthProperties.Privilege privilege = new AuthProperties.Privilege();
        privilege.setSensitivePaths(List.of(
                sensitive("POST", "/course/v2/courses", STAFF_ROLE, TEACHER_ROLE),
                sensitive("DELETE", "/course/v2/courses", STAFF_ROLE, TEACHER_ROLE),
                sensitive("DELETE", "/user/v2/users/email", STAFF_ROLE, STUDENT_ROLE, TEACHER_ROLE),
                sensitive(null, "/user/v2/users", STAFF_ROLE),
                sensitive(null, "/auth/v2/roles", STAFF_ROLE),
                sensitive("DELETE", "/media/v2/files", STAFF_ROLE)));
        properties.setPrivilege(privilege);
        manager = new PrivilegeAuthorizationManager(mock(PrivilegeCache.class), properties);
    }

    @Test
    void teacherCanCallCourseManagement() {
        assertThat(authorize(HttpMethod.POST, "/course/v2/courses/baseInfo/save", TEACHER_ROLE)).isTrue();
    }

    @Test
    void studentCannotCallCourseManagement() {
        assertThat(authorize(HttpMethod.POST, "/course/v2/courses/baseInfo/save", STUDENT_ROLE)).isFalse();
    }

    @Test
    void staffCanQueryUsersButStudentCannot() {
        assertThat(authorize(HttpMethod.GET, "/user/v2/users/1", STAFF_ROLE)).isTrue();
        assertThat(authorize(HttpMethod.GET, "/user/v2/users/1", STUDENT_ROLE)).isFalse();
        assertThat(authorize(HttpMethod.DELETE, "/user/v2/users/email", STUDENT_ROLE)).isTrue();
    }

    @Test
    void ordinaryPathStillAllowsLoggedIn() {
        assertThat(authorize(HttpMethod.GET, "/search/v2/courses/page", STUDENT_ROLE)).isTrue();
    }

    @Test
    void methodSpecificRuleOnlyAppliesToThatMethod() {
        assertThat(authorize(HttpMethod.DELETE, "/media/v2/files/1", STAFF_ROLE)).isTrue();
        assertThat(authorize(HttpMethod.GET, "/media/v2/files/1", STUDENT_ROLE)).isTrue();
    }

    private boolean authorize(HttpMethod method, String path, long roleId) {
        LoginUserDTO user = new LoginUserDTO();
        user.setUserId(roleId);
        user.setRoleId(roleId);
        String role = switch ((int) roleId) {
            case 1 -> AuthConstants.ROLE_STAFF;
            case 3 -> AuthConstants.ROLE_TEACHER;
            default -> AuthConstants.ROLE_STUDENT;
        };
        Authentication authentication = new UsernamePasswordAuthenticationToken(
                user, null, List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority(role)));
        AuthorizationContext context = new AuthorizationContext(
                MockServerWebExchange.from(MockServerHttpRequest.method(method, path).build()));
        AuthorizationResult result = manager.authorize(Mono.just(authentication), context).block();
        return result != null && result.isGranted();
    }

    private static AuthProperties.SensitivePath sensitive(String method, String prefix, Long... roleIds) {
        AuthProperties.SensitivePath sensitive = new AuthProperties.SensitivePath();
        sensitive.setMethod(method);
        sensitive.setPrefix(prefix);
        sensitive.setRoleIds(List.of(roleIds));
        return sensitive;
    }
}
