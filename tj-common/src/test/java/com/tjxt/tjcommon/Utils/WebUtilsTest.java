package com.tjxt.tjcommon.Utils;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebUtilsTest {

    @AfterEach
    void clear() {
        RequestContextHolder.resetRequestAttributes();
    }

    private void bind(MockHttpServletRequest request) {
        RequestContextHolder.setRequestAttributes(
                new ServletRequestAttributes(request, new MockHttpServletResponse()));
    }

    @Test
    void readsSecureFlag() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setSecure(true);
        bind(request);
        assertTrue(WebUtils.isHttpsRequest());
    }

    @Test
    void readsForwardedProto() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Forwarded-Proto", "https,http");
        bind(request);
        assertTrue(WebUtils.isHttpsRequest());
    }

    @Test
    void rejectsPlainHttp() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Forwarded-Proto", "http");
        bind(request);
        assertFalse(WebUtils.isHttpsRequest());
    }

    @Test
    void withoutContextIsFalse() {
        assertFalse(WebUtils.isHttpsRequest());
    }
}
