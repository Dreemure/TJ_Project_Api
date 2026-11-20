package com.tjxt.tjcommon.Utils;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CookieBuilderTest {

    @Test
    void refreshCookieUsesBrowserHostByDefault() {
        var response = new MockHttpServletResponse();

        new CookieBuilder(response).name("admin-refresh").value("demo").httpOnly(true).build();

        String header = response.getHeader("Set-Cookie");
        assertTrue(header.contains("admin-refresh=demo"));
        assertTrue(header.contains("HttpOnly"));
        assertFalse(header.contains("Domain="));
    }

    @Test
    void explicitCookieDomainCanStillBeSet() {
        var response = new MockHttpServletResponse();

        new CookieBuilder(response).name("demo").value("test").domain("example.com").build();

        assertTrue(response.getHeader("Set-Cookie").contains("Domain=example.com"));
    }
}
