package com.tjxt.tjauth.Service.Impl;

import com.tjxt.tjauth.Entity.ClientErrorLog;
import com.tjxt.tjauth.Mapper.ClientErrorLogMapper;
import com.tjxt.tjauth.Model.Dto.ClientErrorReportDTO;
import com.tjxt.tjauth.Service.RefreshRateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ClientErrorLogServiceImplTest {

    private final RefreshRateLimiter limiter = mock(RefreshRateLimiter.class);
    private final ClientErrorLogMapper mapper = mock(ClientErrorLogMapper.class);
    private ClientErrorLogServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ClientErrorLogServiceImpl(limiter);
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
    }

    @Test
    void dropsUnknownAppWithoutTouchingLimiterOrDatabase() {
        ClientErrorReportDTO report = report("other", "boom");

        assertFalse(service.report(report, "10.1.2.3", "junit", 1L));

        verifyNoInteractions(limiter, mapper);
    }

    @Test
    void dropsWhenRateLimited() {
        when(limiter.allow(anyString(), anyInt(), anyLong())).thenReturn(false);

        assertFalse(service.report(report("portal", "boom"), "10.1.2.3", "junit", 1L));

        verify(mapper, never()).insert(any(ClientErrorLog.class));
    }

    @Test
    void truncatesOversizedFieldsAndNormalizesValues() {
        when(limiter.allow(anyString(), anyInt(), anyLong())).thenReturn(true);
        when(mapper.insert(any(ClientErrorLog.class))).thenReturn(1);

        ClientErrorReportDTO report = report(" Portal ", "m".repeat(600));
        report.setLevel(" WARN ");
        report.setStack("s".repeat(5000));
        report.setUrl("u".repeat(300));

        assertTrue(service.report(report, "10.1.2.3", "a".repeat(300), 7L));

        ArgumentCaptor<ClientErrorLog> captor = ArgumentCaptor.forClass(ClientErrorLog.class);
        verify(mapper).insert(captor.capture());
        ClientErrorLog saved = captor.getValue();
        assertEquals("portal", saved.getApp());
        assertEquals("warn", saved.getLevel());
        assertEquals(500, saved.getMessage().length());
        assertEquals(4000, saved.getStack().length());
        assertEquals(255, saved.getUrl().length());
        assertEquals(255, saved.getUserAgent().length());
        assertEquals(7L, saved.getUserId());
        assertNotNull(saved.getCreatedAt());
        verify(limiter).allow("tj:auth:rl:client-error:ip:10.1.2.3",
                ClientErrorLogServiceImpl.RATE_LIMIT_PER_MINUTE, 60L);
    }

    @Test
    void defaultsBlankMessageAndLevel() {
        when(limiter.allow(anyString(), anyInt(), anyLong())).thenReturn(true);
        when(mapper.insert(any(ClientErrorLog.class))).thenReturn(1);

        ClientErrorReportDTO report = new ClientErrorReportDTO();
        report.setApp("admin");
        report.setMessage("   ");

        assertTrue(service.report(report, null, null, null));

        ArgumentCaptor<ClientErrorLog> captor = ArgumentCaptor.forClass(ClientErrorLog.class);
        verify(mapper).insert(captor.capture());
        assertEquals("unknown error", captor.getValue().getMessage());
        assertEquals("error", captor.getValue().getLevel());
        assertEquals("admin", captor.getValue().getApp());
    }

    @Test
    void returnsFalseWhenInsertFails() {
        when(limiter.allow(anyString(), anyInt(), anyLong())).thenReturn(true);
        when(mapper.insert(any(ClientErrorLog.class))).thenReturn(0);

        assertFalse(service.report(report("portal", "boom"), "10.1.2.3", "junit", 1L));
    }

    @Test
    void deleteBeforeDelegatesThresholdAndLimitToMapper() {
        LocalDateTime threshold = LocalDateTime.of(2026, 1, 1, 3, 45);
        when(mapper.deleteBefore(threshold, 500)).thenReturn(12);

        assertEquals(12, service.deleteBefore(threshold, 500));

        verify(mapper).deleteBefore(threshold, 500);
    }

    @Test
    void deleteBeforeClampsNonPositiveLimit() {
        LocalDateTime threshold = LocalDateTime.of(2026, 1, 1, 3, 45);
        when(mapper.deleteBefore(threshold, 1)).thenReturn(0);

        assertEquals(0, service.deleteBefore(threshold, 0));

        verify(mapper).deleteBefore(threshold, 1);
    }

    @Test
    void countAllDelegatesToMapper() {
        when(mapper.countAll()).thenReturn(321L);

        assertEquals(321L, service.countAll());

        verify(mapper).countAll();
    }

    private static ClientErrorReportDTO report(String app, String message) {
        ClientErrorReportDTO report = new ClientErrorReportDTO();
        report.setApp(app);
        report.setMessage(message);
        return report;
    }
}
