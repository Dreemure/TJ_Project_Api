package com.tjxt.tjauth.Filter;

import com.tjxt.tjauth.Config.AuthProperties;
import com.tjxt.tjauth.Service.RefreshRateLimiter;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RefreshRateLimitFilterTest {

    private final RefreshRateLimiter limiter = mock(RefreshRateLimiter.class);
    private RefreshRateLimitFilter filter;

    @BeforeEach
    void setUp() {
        filter = new RefreshRateLimitFilter(new AuthProperties(), limiter);
    }

    @Test
    void rejectsWhenLimitExceeded() throws Exception {
        when(limiter.allow(anyString(), anyInt(), anyLong())).thenReturn(false);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/v2/accounts/refresh");
        request.setCookies(new Cookie("refresh", "token"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        assertEquals(429, response.getStatus());
        assertEquals("60", response.getHeader("Retry-After"));
        assertTrue(response.getContentAsString().contains("\"code\":429"));
    }

    @Test
    void passesWhenUnderLimit() throws Exception {
        when(limiter.allow(anyString(), anyInt(), anyLong())).thenReturn(true);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/v2/accounts/refresh");
        request.setCookies(new Cookie("refresh", "token"));
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        assertNotNull(chain.getRequest());
    }

    @Test
    void ignoresNonRefreshPath() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(new MockHttpServletRequest("POST", "/v2/accounts/login"),
                new MockHttpServletResponse(), chain);
        assertNotNull(chain.getRequest());
        verifyNoInteractions(limiter);
    }

    @Test
    void ignoresNonPostMethod() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(new MockHttpServletRequest("GET", "/v2/accounts/refresh"),
                new MockHttpServletResponse(), chain);
        assertNotNull(chain.getRequest());
        verifyNoInteractions(limiter);
    }
}
