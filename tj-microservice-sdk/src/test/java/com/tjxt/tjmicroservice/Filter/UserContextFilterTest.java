package com.tjxt.tjmicroservice.Filter;

import com.alibaba.fastjson2.JSON;
import com.tjxt.tjcommon.Constants.AuthConstants;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserContextFilterTest {

    private final UserContextFilter filter = new UserContextFilter();

    @AfterEach
    void cleanUp() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void mapsUserTypeAndRoleCodeToAuthorities() throws Exception {
        LoginUserDTO user = new LoginUserDTO();
        user.setUserId(1L);
        user.setType(1);
        user.setRoleName("admin");
        String header = Base64.getEncoder()
                .encodeToString(JSON.toJSONString(user).getBytes(StandardCharsets.UTF_8));

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(AuthConstants.USER_HEADER, header);
        AtomicReference<Authentication> seen = new AtomicReference<>();
        FilterChain chain = (req, res) ->
                seen.set(SecurityContextHolder.getContext().getAuthentication());

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertNotNull(seen.get());
        Set<String> authorities = seen.get().getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());
        assertTrue(authorities.contains("ROLE_STAFF"));
        assertTrue(authorities.contains("ROLE_ADMIN"));
        // 请求结束后必须清理，避免线程池复用导致身份串号
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void leavesContextEmptyWithoutUserHeader() throws Exception {
        AtomicReference<Authentication> seen = new AtomicReference<>();
        FilterChain chain = (req, res) ->
                seen.set(SecurityContextHolder.getContext().getAuthentication());

        filter.doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(), chain);

        assertNull(seen.get());
    }
}
