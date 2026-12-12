package com.tjxt.tjauth.Filter;

import com.tjxt.tjauth.Config.AuthProperties;
import com.tjxt.tjauth.Service.RefreshRateLimiter;
import com.tjxt.tjcommon.Security.SecurityAudit;
import com.tjxt.tjcommon.Security.SecurityAuditEvent;
import com.tjxt.tjcommon.Security.SecurityAuditListener;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class LoginRateLimitFilterTest {

    private final RefreshRateLimiter limiter = mock(RefreshRateLimiter.class);
    private LoginRateLimitFilter filter;

    @BeforeEach
    void setUp() {
        filter = new LoginRateLimitFilter(new AuthProperties(), limiter);
    }

    @Test
    void rejectsWhenLimitExceeded() throws Exception {
        when(limiter.allow(anyString(), anyInt(), anyLong())).thenReturn(false);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/v2/accounts/login");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        assertEquals(429, response.getStatus());
        assertEquals("60", response.getHeader("Retry-After"));
        assertTrue(response.getContentAsString().contains("\"code\":429"));
    }

    @Test
    void passesWhenUnderLimit() throws Exception {
        when(limiter.allow(anyString(), anyInt(), anyLong())).thenReturn(true);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/v2/accounts/admin/login");
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        assertNotNull(chain.getRequest());
    }

    @Test
    void ignoresRefreshPath() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(new MockHttpServletRequest("POST", "/v2/accounts/refresh"),
                new MockHttpServletResponse(), chain);
        assertNotNull(chain.getRequest());
        verifyNoInteractions(limiter);
    }

    @Test
    void ignoresGetMethod() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(new MockHttpServletRequest("GET", "/v2/accounts/login"),
                new MockHttpServletResponse(), chain);
        assertNotNull(chain.getRequest());
        verifyNoInteractions(limiter);
    }

    @Test
    void publishesRateLimitedEventWithRequestSource() throws Exception {
        when(limiter.allow(anyString(), anyInt(), anyLong())).thenReturn(false);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/v2/accounts/login");
        request.setRemoteAddr("10.1.2.3");
        request.addHeader("User-Agent", "junit-agent");
        List<SecurityAuditEvent> events = new CopyOnWriteArrayList<>();
        SecurityAuditListener listener = events::add;
        SecurityAudit.addListener(listener);
        try {
            filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
        } finally {
            SecurityAudit.removeListener(listener);
        }
        assertEquals(1, events.size());
        SecurityAuditEvent event = events.get(0);
        assertEquals("rate_limited", event.event());
        assertEquals("10.1.2.3", event.ip());
        assertEquals("junit-agent", event.userAgent());
        assertTrue(event.detail().contains("\"endpoint\":\"login\""));
        assertTrue(event.detail().contains("\"limit\":30"));
    }

    @Test
    void doesNotPublishRateLimitedWhenAllowed() throws Exception {
        when(limiter.allow(anyString(), anyInt(), anyLong())).thenReturn(true);
        List<SecurityAuditEvent> events = new CopyOnWriteArrayList<>();
        SecurityAuditListener listener = events::add;
        SecurityAudit.addListener(listener);
        try {
            filter.doFilter(new MockHttpServletRequest("POST", "/v2/accounts/login"),
                    new MockHttpServletResponse(), new MockFilterChain());
        } finally {
            SecurityAudit.removeListener(listener);
        }
        assertTrue(events.isEmpty());
    }
}
