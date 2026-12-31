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

import com.superhumans.medicationsheet.legacy.LegacyImport;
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

    @Test void missingReviewMigrationIsActionable() {
        var auth = login("ADMINISTRATOR");
        when(service.execute("patient=7",TOKEN,42L)).thenThrow(
                new IllegalStateException(new java.sql.SQLException("route", "S0001", 52030)));
        var response = api.apply(new Request("patient=7",TOKEN),auth);
        assertEquals(503, response.getStatusCode().value());
        assertTrue(response.getBody().toString().contains("route-review.sql"));
    }

    @Test void backgroundApplyReturnsBeforeCompletionAndRestrictsStatus() throws Exception {
        var auth = login("ADMINISTRATOR");
        var release = new java.util.concurrent.CountDownLatch(1);
        var expected = new LegacyImportService.Report(2,0,Map.of(),null);
        var published = new java.util.concurrent.CountDownLatch(1);
        var snapshot = new LegacyImport.Progress(LegacyImport.Stage.IMPORTING,1,2);
        when(service.execute(eq("all"),eq(TOKEN),eq(42L),any())).thenAnswer(call -> {
            java.util.function.Consumer<LegacyImport.Progress> progress = call.getArgument(3);
            progress.accept(snapshot);
            published.countDown();
            assertSame(auth, SecurityContextHolder.getContext().getAuthentication());
            assertTrue(release.await(5,java.util.concurrent.TimeUnit.SECONDS));
            return expected;
        });
        var request = new Request("all",TOKEN,true);
        var started = api.apply(request,auth);
        assertEquals(202,started.getStatusCode().value());
        var id = (java.util.UUID)((Map<?,?>)started.getBody()).get("jobId");
        try {
            assertTrue(published.await(3,java.util.concurrent.TimeUnit.SECONDS));
            var status = api.status(id,auth);
            assertEquals(202,status.getStatusCode().value());
            assertEquals(snapshot,((Map<?,?>)status.getBody()).get("progress"));
            assertEquals(409,api.apply(request,auth).getStatusCode().value());
            var other = new UsernamePasswordAuthenticationToken("other",43L,auth.getAuthorities());
            assertEquals(404,api.status(id,other).getStatusCode().value());
        } finally { release.countDown(); }
        for (int i=0; i<200 && api.status(id,auth).getStatusCode().value()==202; i++) Thread.sleep(10);
        assertEquals(expected,api.status(id,auth).getBody());
        verify(service).execute(eq("all"),eq(TOKEN),eq(42L),any());
        login("AUDITOR");
        assertThrows(AccessDeniedException.class, () -> api.status(id,auth));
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
