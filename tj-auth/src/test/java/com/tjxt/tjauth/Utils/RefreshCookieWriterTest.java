package com.tjxt.tjauth.Utils;

import com.tjxt.tjauth.Config.AuthProperties;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RefreshCookieWriterTest {

    private final AuthProperties properties = new AuthProperties();
    private final RefreshCookieWriter writer = new RefreshCookieWriter(properties);
    private MockHttpServletResponse response;

    @AfterEach
    void clear() {
        RequestContextHolder.resetRequestAttributes();
    }

    private void bind(MockHttpServletRequest request) {
        response = new MockHttpServletResponse();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request, response));
    }

    @Test
    void httpRequestWritesNonSecureHttpOnlyCookie() {
        bind(new MockHttpServletRequest());
        writer.write("refresh", "token", 3600);
        Cookie cookie = response.getCookie("refresh");
        assertNotNull(cookie);
        assertTrue(cookie.isHttpOnly());
        assertFalse(cookie.getSecure());
        assertEquals("Lax", cookie.getAttribute("SameSite"));
        assertEquals(3600, cookie.getMaxAge());
    }

    @Test
    void httpsRequestAddsSecure() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Forwarded-Proto", "https");
        bind(request);
        writer.write("refresh", "token", -1);
        assertTrue(response.getCookie("refresh").getSecure());
    }

    @Test
    void configuredFlagForcesSecure() {
        properties.getJwt().setCookieSecure(true);
        bind(new MockHttpServletRequest());
        writer.write("admin-refresh", "token", 0);
        assertTrue(response.getCookie("admin-refresh").getSecure());
    }
}
