package com.tjxt.tjauth.Controller;

import com.tjxt.tjauth.Model.Dto.SecurityAuditLogQuery;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class SecurityAuditLogControllerTest {

    @Test
    void exposesAdminOnlyAuditLogEndpoint() throws Exception {
        RequestMapping mapping = SecurityAuditLogController.class.getAnnotation(RequestMapping.class);
        assertArrayEquals(new String[]{"/v2/audit-logs"}, mapping.value());

        Method method = SecurityAuditLogController.class.getMethod("listAuditLogs", SecurityAuditLogQuery.class);
        PreAuthorize preAuthorize = method.getAnnotation(PreAuthorize.class);
        assertNotNull(preAuthorize);
        assertEquals("hasRole('ADMIN')", preAuthorize.value());
        assertNotNull(method.getAnnotation(GetMapping.class));
    }
}
