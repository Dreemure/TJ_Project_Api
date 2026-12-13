package com.tjxt.tjauth.Controller;

import com.tjxt.tjauth.Model.Dto.ClientErrorLogQuery;
import com.tjxt.tjauth.Model.Dto.ClientErrorReportDTO;
import com.tjxt.tjauth.Service.IClientErrorLogService;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class ClientErrorLogControllerTest {

    @Test
    void exposesAnonymousReportEndpoints() throws Exception {
        RequestMapping mapping = ClientErrorLogController.class.getAnnotation(RequestMapping.class);
        assertArrayEquals(new String[]{"/v2/client-errors"}, mapping.value());

        Method jsonReport = ClientErrorLogController.class.getMethod("report",
                ClientErrorReportDTO.class, HttpServletRequest.class, LoginUserDTO.class);
        PostMapping jsonPost = jsonReport.getAnnotation(PostMapping.class);
        assertNotNull(jsonPost);
        assertArrayEquals(new String[]{MediaType.APPLICATION_JSON_VALUE}, jsonPost.consumes());

        Method beaconReport = ClientErrorLogController.class.getMethod("reportByBeacon",
                String.class, HttpServletRequest.class, LoginUserDTO.class);
        PostMapping beaconPost = beaconReport.getAnnotation(PostMapping.class);
        assertNotNull(beaconPost);
        assertArrayEquals(new String[]{MediaType.TEXT_PLAIN_VALUE}, beaconPost.consumes());
    }

    @Test
    void protectsQueryEndpointWithAuthorityOrAdminRole() throws Exception {
        Method method = ClientErrorLogController.class.getMethod("page", ClientErrorLogQuery.class);
        PreAuthorize preAuthorize = method.getAnnotation(PreAuthorize.class);
        assertNotNull(preAuthorize);
        assertEquals("hasAuthority('system:error:view') or hasRole('ADMIN')", preAuthorize.value());
        assertNotNull(method.getAnnotation(GetMapping.class));
    }

    @Test
    void reportAlwaysReturnsNoContentEvenWhenServiceRejects() {
        IClientErrorLogService service = mock(IClientErrorLogService.class);
        ClientErrorLogController controller = new ClientErrorLogController(service);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/v2/client-errors");
        request.addHeader("x-client-ip", "10.1.2.3");
        request.addHeader("User-Agent", "junit-agent");

        ClientErrorReportDTO report = new ClientErrorReportDTO();
        report.setApp("portal");
        report.setMessage("boom");

        ResponseEntity<Void> response = controller.report(report, request, null);

        assertEquals(204, response.getStatusCode().value());
        verify(service).report(eq(report), eq("10.1.2.3"), eq("junit-agent"), any());
    }

    @Test
    void beaconEndpointParsesJsonTextAndReturnsNoContent() {
        IClientErrorLogService service = mock(IClientErrorLogService.class);
        ClientErrorLogController controller = new ClientErrorLogController(service);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/v2/client-errors");

        ResponseEntity<Void> response = controller.reportByBeacon(
                "{\"app\":\"portal\",\"message\":\"boom\"}", request, null);

        assertEquals(204, response.getStatusCode().value());
        verify(service).report(any(ClientErrorReportDTO.class), anyString(), any(), any());
    }
}
