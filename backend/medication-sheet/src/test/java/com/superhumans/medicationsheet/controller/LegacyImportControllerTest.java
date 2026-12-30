package com.superhumans.medicationsheet.controller;

import com.superhumans.medicationsheet.service.LegacyImportService;
import com.superhumans.medicationsheet.controller.LegacyImportController.Request;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LegacyImportControllerTest {
    @EnableMethodSecurity
    static class Security {}

    private final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
    private final LegacyImportService service = mock(LegacyImportService.class);
    private LegacyImportController api;
    private static final String TOKEN = "a".repeat(64);

    @BeforeEach void setup() {
        context.registerBean(LegacyImportService.class, () -> service);
        context.register(Security.class, LegacyImportController.class);
        context.refresh();
        api = context.getBean(LegacyImportController.class);
    }

    @AfterEach void close() {
        SecurityContextHolder.clearContext();
        context.close();
    }

    private UsernamePasswordAuthenticationToken login(String role) {
        var auth = new UsernamePasswordAuthenticationToken("test", 42L, List.of(new SimpleGrantedAuthority("ROLE_"+role)));
        SecurityContextHolder.getContext().setAuthentication(auth);
        return auth;
    }

    @Test void auditorCannotReadOrWrite() {
        var auth = login("AUDITOR");
        assertThrows(AccessDeniedException.class, api::history);
        assertThrows(AccessDeniedException.class, () -> api.preview(new Request("all",null), auth));
        assertThrows(AccessDeniedException.class, () -> api.apply(new Request("all",TOKEN), auth));
        verifyNoInteractions(service);
    }

    @Test void invalidRequestCannotBecomeMassImport() {
        var auth = login("ADMINISTRATOR");
        for (String scope : List.of("sheet=0","patient=2147483648","all=1","sheet=1;","")) {
            assertEquals(400, api.preview(new Request(scope,null),auth).getStatusCode().value());
        }
        assertEquals(400, api.apply(new Request("all",null),auth).getStatusCode().value());
        assertEquals(400, api.preview(new Request("all",TOKEN),auth).getStatusCode().value());
        verifyNoInteractions(service);
    }

    @Test void distinguishesMissingSourceFromMissingJournalWithoutReturningSqlDetails() {
        var auth = login("ADMINISTRATOR");
        when(service.history()).thenThrow(new IllegalStateException(
                new java.sql.SQLException("secret llp_import.legacy_sheet", "S0002", 208)));
        var history = api.history();
        assertEquals(503, history.getStatusCode().value());
        assertTrue(history.getBody().toString().contains("llp_import.legacy_sheet"));
        assertFalse(history.getBody().toString().contains("secret"));
        when(service.execute("all",null,42L)).thenThrow(new IllegalStateException(
                new java.sql.SQLException("secret dbo.MedicineListItem", "S0002", 208)));
        var result = api.preview(new Request("all",null),auth);
        assertEquals(503, result.getStatusCode().value());
        assertTrue(result.getBody().toString().contains("dbo.MedicineListItem"));
        assertFalse(result.getBody().toString().contains("secret"));
    }

    @Test void routeConflictIdentifiesSourceSheetAndOneBasedRow() {
        var auth = login("ADMINISTRATOR");
        when(service.execute("patient=7",null,42L))
                .thenThrow(new com.superhumans.medicationsheet.legacy.Projection.InvalidRoute(58,3,true));
        var response = api.preview(new Request("patient=7",null),auth);
        assertEquals(409, response.getStatusCode().value());
        assertTrue(response.getBody().toString().contains("Листок №58, рядок 3 — спосіб введення не вказано"));
    }

    @Test void adminCanConfirmOnlyWithToken() {
        var auth = login("ADMINISTRATOR");
        var result = new LegacyImportService.Report(1,0,Map.of(),TOKEN);
        when(service.execute("sheet=2",null,42L)).thenReturn(result);
        assertEquals(result,api.preview(new Request("sheet=2",null),auth).getBody());
        api.apply(new Request("sheet=2",TOKEN),auth);
        verify(service).execute("sheet=2",TOKEN,42L);
        api.history();
        verify(service).history();
    }
}
