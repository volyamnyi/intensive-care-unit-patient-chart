package com.superhumans.shifthandover.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.superhumans.entity.core.User;
import com.superhumans.entity.core.UserRole;
import com.superhumans.repository.core.UserRepository;
import com.superhumans.shifthandover.service.HandoverFailure;
import com.superhumans.shifthandover.service.HandoverService;
import com.superhumans.service.PermissionService;
import com.superhumans.shifthandover.service.HandoverUserContext;
import com.superhumans.shifthandover.service.HandoverAuthorityService;
import com.superhumans.shifthandover.service.HandoverClinicalService;
import com.superhumans.shifthandover.service.HandoverAmendmentService;
import com.superhumans.shifthandover.service.HandoverCalendarService;
import com.superhumans.shifthandover.service.HandoverRecipientService;
import com.superhumans.shifthandover.service.HandoverQueryService;
import com.superhumans.shifthandover.service.HandoverReportService;
import com.superhumans.shifthandover.service.HandoverPatientPprService;
import com.superhumans.shifthandover.service.HandoverPprViewService;
import com.superhumans.shifthandover.service.HandoverListPprService;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

class HandoverControllerTest {
    private AnnotationConfigWebApplicationContext context;
    private MockMvc mvc;
    private HandoverService service;
    private UserRepository users;
    private HandoverAuthorityService authority;
    private HandoverClinicalService clinical;
    private HandoverAmendmentService amendments;
    private HandoverRecipientService recipients;
    private final UUID id = UUID.randomUUID();

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableMethodSecurity
    static class Config {
        @Bean HandoverService service() { return mock(HandoverService.class); }
        @Bean UserRepository users() { return mock(UserRepository.class); }
        @Bean HandoverAuthorityService authority() { return mock(HandoverAuthorityService.class); }
        @Bean HandoverClinicalService clinical() { return mock(HandoverClinicalService.class); }
        @Bean HandoverAmendmentService amendments() { return mock(HandoverAmendmentService.class); }
        @Bean HandoverRecipientService recipients() { return mock(HandoverRecipientService.class); }
        @Bean HandoverQueryService query() { return mock(HandoverQueryService.class); }
        @Bean HandoverCalendarService calendar() { return mock(HandoverCalendarService.class); }
        @Bean HandoverReportService reports() { return mock(HandoverReportService.class); }
        @Bean HandoverPatientPprService patientPpr() { return mock(HandoverPatientPprService.class); }
        @Bean HandoverPprViewService pprView() { return mock(HandoverPprViewService.class); }
        @Bean HandoverListPprService listPpr() { return mock(HandoverListPprService.class); }
        @Bean HandoverPatientPprController patientPprController(HandoverPatientPprService patientPpr,
                UserRepository users) {
            return new HandoverPatientPprController(patientPpr, new HandoverUserContext(users));
        }
        @Bean HandoverPprReadController pprReadController(HandoverPprViewService pprView,
                UserRepository users) {
            return new HandoverPprReadController(pprView, new HandoverUserContext(users));
        }
        @Bean HandoverListPprController listPprController(HandoverListPprService listPpr, UserRepository users) {
            return new HandoverListPprController(listPpr, new HandoverUserContext(users));
        }
        @Bean HandoverReportController reportController(HandoverReportService reports, UserRepository users) {
            return new HandoverReportController(reports, new HandoverUserContext(users));
        }
        @Bean HandoverQueryController queryController(HandoverQueryService query, HandoverCalendarService calendar,
                UserRepository users) {
            return new HandoverQueryController(query, calendar, new HandoverUserContext(users));
        }
        @Bean HandoverRecipientController recipientController(HandoverRecipientService recipients, UserRepository users) {
            return new HandoverRecipientController(recipients, new HandoverUserContext(users));
        }
        @Bean HandoverAmendmentController amendmentController(HandoverAmendmentService amendments, UserRepository users) {
            return new HandoverAmendmentController(amendments, new HandoverUserContext(users));
        }
        @Bean HandoverClinicalController clinicalController(HandoverClinicalService clinical, UserRepository users) {
            return new HandoverClinicalController(clinical, new HandoverUserContext(users));
        }
        @Bean HandoverAuthorityController authorityController(HandoverAuthorityService authority, UserRepository users) {
            return new HandoverAuthorityController(authority, new HandoverUserContext(users), null);
        }
        @Bean HandoverController controller(HandoverService service, UserRepository users) {
            return new HandoverController(service, new HandoverUserContext(users));
        }
        @Bean PermissionService permissionService() { return mock(PermissionService.class); }
@Bean HandoverExceptionHandler advice() { return new HandoverExceptionHandler(); }
        @Bean SecurityFilterChain security(HttpSecurity http) throws Exception {
            return http.csrf(csrf -> csrf.disable())
                    .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                    .exceptionHandling(errors -> errors.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                    .build();
        }
    }

    @BeforeEach
    void setup() {
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.register(Config.class);
        context.refresh();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        service = context.getBean(HandoverService.class);
        users = context.getBean(UserRepository.class);
        authority = context.getBean(HandoverAuthorityService.class);
        clinical = context.getBean(HandoverClinicalService.class);
        amendments = context.getBean(HandoverAmendmentService.class);
        recipients = context.getBean(HandoverRecipientService.class);
        when(users.findByLogin("doctor")).thenReturn(Optional.of(User.builder()
                .id(11L).login("doctor").role(UserRole.DOCTOR).deleted(false).build()));
        when(users.findByLogin("admin")).thenReturn(Optional.of(User.builder()
                .id(10L).login("admin").role(UserRole.ADMINISTRATOR).deleted(false).build()));
        when(users.findByLogin("head")).thenReturn(Optional.of(User.builder()
                .id(12L).login("head").role(UserRole.HEAD_OF_DEPARTMENT).deleted(false).build()));
    }

    @AfterEach
    void close() {
        context.close();
    }

    @Test
    void anonymousAndNurseCannotReachConfirmationService() throws Exception {
        mvc.perform(post("/api/handovers/" + id + "/submit").contentType(MediaType.APPLICATION_JSON)
                .content(body())).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/handovers/" + id + "/submit").with(user("nurse").roles("NURSE"))
                .contentType(MediaType.APPLICATION_JSON).content(body())).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test
    void serverResolvesActorAndRouteSelectsAction() throws Exception {
        when(service.execute(any(), eq(id), any())).thenReturn(new HandoverService.Result(id, 3, 1, "AWAITING_ACCEPTANCE"));
        mvc.perform(post("/api/handovers/" + id + "/submit").with(user("doctor").roles("DOCTOR"))
                .contentType(MediaType.APPLICATION_JSON).content(body()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("AWAITING_ACCEPTANCE"));
        verify(service).execute(eq(new HandoverService.Actor(11, "DOCTOR")), eq(id),
                org.mockito.ArgumentMatchers.argThat(command -> command.action().equals("SUBMIT")));
    }

    @Test
    void unavailableSourcesAreExplicitAndDoNotReturnFalseSuccess() throws Exception {
        when(service.execute(any(), eq(id), any())).thenThrow(
                new HandoverFailure(503, "HANDOVER_SOURCES_UNAVAILABLE", "Джерело недоступне."));
        mvc.perform(post("/api/handovers/" + id + "/submit").with(user("doctor").roles("DOCTOR"))
                .contentType(MediaType.APPLICATION_JSON).content(body()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("HANDOVER_SOURCES_UNAVAILABLE"));
    }

    @Test
    void deletedSessionUserCannotExecute() throws Exception {
        when(users.findByLogin("doctor")).thenReturn(Optional.empty());
        mvc.perform(post("/api/handovers/" + id + "/submit").with(user("doctor").roles("DOCTOR"))
                .contentType(MediaType.APPLICATION_JSON).content(body())).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    private String body() {
        return "{\"requestKey\":\"" + UUID.randomUUID() + "\",\"expectedVersion\":2,"
                + "\"revision\":1,\"action\":\"ACCEPT\",\"summary\":\"\","
                + "\"noIssues\":false,\"administrative\":false,\"checklist\":true}";
    }

    @Test
    void onlyAdministratorCanBootstrapMembershipAndActorComesFromSession() throws Exception {
        String path = "/api/handovers/authority/departments/" + id + "/members/11";
        String body = "{\"requestKey\":\"" + UUID.randomUUID()
                + "\",\"expectedVersion\":-1,\"active\":true,\"managesAssignments\":true,\"reason\":\"Explicit authority\"}";
        for (String role : new String[] {"DOCTOR", "HEAD_OF_DEPARTMENT", "NURSE"}) {
            mvc.perform(put(path).with(user("doctor").roles(role)).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(authority);
        when(authority.changeMember(any(), eq(id), eq(11L), any()))
                .thenReturn(new HandoverAuthorityService.Result(id, 0));
        mvc.perform(put(path).with(user("admin").roles("ADMINISTRATOR"))
                .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(0));
        verify(authority).changeMember(eq(new HandoverService.Actor(10, "ADMINISTRATOR")), eq(id), eq(11L), any());
    }

    @Test
    void authorityErrorsAreSafeAndVersionConflictIs409() throws Exception {
        when(authority.revokeGrant(any(), eq(id), any()))
                .thenThrow(new HandoverFailure(409, "VERSION_CONFLICT", "Повноваження змінилися."));
        mvc.perform(post("/api/handovers/authority/grants/" + id + "/revoke")
                .with(user("admin").roles("ADMINISTRATOR")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestKey\":\"" + UUID.randomUUID() + "\",\"expectedVersion\":0,\"reason\":\"Revoke\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
    }

    @Test
    void anonymousCannotReadAuthorityRecords() throws Exception {
        mvc.perform(get("/api/handovers/authority/grants/" + id)).andExpect(status().isUnauthorized());
        verifyNoInteractions(authority);
    }

    @Test
    void staleAdministratorSessionCannotManageAuthorityAfterRoleChange() throws Exception {
        when(users.findByLogin("admin")).thenReturn(Optional.of(User.builder()
                .id(10L).login("admin").role(UserRole.DOCTOR).deleted(false).build()));
        mvc.perform(get("/api/handovers/authority/grants/" + id)
                .with(user("admin").roles("ADMINISTRATOR"))).andExpect(status().isForbidden());
        verifyNoInteractions(authority);
    }

    @Test
    void grantCreateParsesExplicitScopeAndIntervalWithoutClientSelectedActor() throws Exception {
        UUID grantId = UUID.randomUUID();
        when(authority.createGrant(any(), any())).thenReturn(new HandoverAuthorityService.Result(grantId, 0));
        mvc.perform(post("/api/handovers/authority/grants")
                .with(user("admin").roles("ADMINISTRATOR")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestKey\":\"" + UUID.randomUUID() + "\",\"userId\":2,\"departmentId\":\"" + id
                        + "\",\"validFrom\":\"2026-11-27T06:00:00Z\",\"validUntil\":\"2026-11-28T06:00:00Z\","
                        + "\"reason\":\"Explicit personal permission\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(grantId.toString()));
        verify(authority).createGrant(eq(new HandoverService.Actor(10, "ADMINISTRATOR")),
                org.mockito.ArgumentMatchers.argThat(value -> value.userId() == 2
                        && value.departmentId().equals(id) && value.validUntil().isAfter(value.validFrom())));
    }

    @Test
    void manualAttestationIsExplicitAndAttributedToSessionDoctor() throws Exception {
        when(clinical.attest(any(), eq(id), any())).thenReturn(new HandoverService.Result(id, 4, 1, "DRAFT"));
        mvc.perform(post("/api/handovers/" + id + "/source/manual")
                .with(user("doctor").roles("DOCTOR")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"mutation\":" + mutationBody() + ",\"reason\":\"Source unavailable\","
                        + "\"provenance\":\"Manual department review\",\"complete\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(4));
        verify(clinical).attest(eq(new HandoverService.Actor(11, "DOCTOR")), eq(id),
                org.mockito.ArgumentMatchers.argThat(value -> value.complete()
                        && value.provenance().equals("Manual department review")));
    }

    @Test
    void technicalAdministratorCannotAuthorClinicalManualAttestation() throws Exception {
        mvc.perform(post("/api/handovers/" + id + "/source/manual")
                .with(user("admin").roles("ADMINISTRATOR")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"mutation\":" + mutationBody() + ",\"reason\":\"Unavailable\","
                        + "\"provenance\":\"Manual\",\"complete\":true}")).andExpect(status().isForbidden());
        verifyNoInteractions(clinical);
    }

    @Test
    void reviewUsesActualSessionIdentityAndNeverChangesFromReading() throws Exception {
        when(clinical.cards(any(), eq(id), eq(1))).thenReturn(java.util.List.of());
        mvc.perform(get("/api/handovers/" + id + "/revisions/1/patients")
                .with(user("doctor").roles("DOCTOR"))).andExpect(status().isOk());
        verify(clinical, never()).review(any(), any(), any(), any(), anyBoolean());
        UUID card = UUID.randomUUID();
        when(clinical.review(any(), eq(id), eq(card), any(), eq(true)))
                .thenReturn(new HandoverService.Result(id, 9, 1, "AWAITING_ACCEPTANCE"));
        mvc.perform(put("/api/handovers/" + id + "/reviews/" + card)
                .with(user("doctor").roles("DOCTOR")).contentType(MediaType.APPLICATION_JSON).content(mutationBody()))
                .andExpect(status().isOk());
        verify(clinical).review(eq(new HandoverService.Actor(11, "DOCTOR")), eq(id), eq(card), any(), eq(true));
    }

    private String mutationBody() {
        return "{\"requestKey\":\"" + UUID.randomUUID() + "\",\"expectedVersion\":3,\"revision\":1}";
    }

    @Test
    void amendmentCreationUsesSessionAuthorAndExplicitOriginalRevision() throws Exception {
        UUID amendment = UUID.randomUUID();
        when(amendments.create(any(), eq(id), any())).thenReturn(new HandoverAmendmentService.Result(amendment, 0, "DRAFT"));
        mvc.perform(post("/api/handovers/" + id + "/amendments").with(user("doctor").roles("DOCTOR"))
                .contentType(MediaType.APPLICATION_JSON).content(amendmentBody()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(amendment.toString()));
        verify(amendments).create(eq(new HandoverService.Actor(11, "DOCTOR")), eq(id),
                org.mockito.ArgumentMatchers.argThat(input -> input.originalRevision() == 1
                        && input.expectedHandoverVersion() == 6));
    }

    @Test
    void amendmentPersonalActionsDoNotInheritPrimaryAdministrativeOverride() throws Exception {
        mvc.perform(post("/api/handovers/" + id + "/amendments").with(user("nurse").roles("NURSE"))
                .contentType(MediaType.APPLICATION_JSON).content(amendmentBody())).andExpect(status().isForbidden());
        mvc.perform(post("/api/handovers/" + id + "/amendments/" + UUID.randomUUID() + "/acknowledge")
                .with(user("admin").roles("ADMINISTRATOR")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestKey\":\"" + UUID.randomUUID() + "\",\"expectedVersion\":1}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(amendments);
    }

    @Test
    void amendmentConflictUsesSafeDomainErrorResponse() throws Exception {
        UUID amendment = UUID.randomUUID();
        when(amendments.acknowledge(any(), eq(id), eq(amendment), any()))
                .thenThrow(new HandoverFailure(409, "VERSION_CONFLICT", "Доповнення змінилося."));
        mvc.perform(post("/api/handovers/" + id + "/amendments/" + amendment + "/acknowledge")
                .with(user("doctor").roles("DOCTOR")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestKey\":\"" + UUID.randomUUID() + "\",\"expectedVersion\":1}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
    }

    private String amendmentBody() {
        return "{\"requestKey\":\"" + UUID.randomUUID() + "\",\"expectedHandoverVersion\":6,"
                + "\"originalRevision\":1,\"content\":\"Synthetic amendment\",\"reason\":\"Late data\"}";
    }

    @Test
    void currentAndProgressQueriesRequireClinicalRoleWithoutImplicitCreation() throws Exception {
        mvc.perform(get("/api/handovers/current").param("departmentId", UUID.randomUUID().toString()))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/handovers/current").with(user("nurse").roles("NURSE"))
                .param("departmentId", UUID.randomUUID().toString())).andExpect(status().isForbidden());
        mvc.perform(get("/api/handovers/" + id + "/progress").with(user("nurse").roles("NURSE")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(context.getBean(HandoverQueryService.class));
    }

    @Test
    void calendarIsReadOnlyScopedAndRejectsNurse() throws Exception {
        HandoverCalendarService calendarService = context.getBean(HandoverCalendarService.class);
        when(calendarService.calendar(any(), eq(id), any(), any())).thenReturn(
                new HandoverCalendarService.Calendar(id, "Europe/Kyiv",
                        java.time.Instant.parse("2026-11-27T06:00:00Z"),
                        java.time.LocalDate.of(2026, 11, 30),
                        java.time.Instant.parse("2026-12-01T07:00:00Z"),
                        java.time.LocalDate.of(2026, 11, 30), java.time.LocalDate.of(2026, 12, 01),
                        java.util.List.of()));
        mvc.perform(get("/api/handovers/departments/" + id + "/calendar")
                .with(user("doctor").roles("DOCTOR"))
                .param("from", "2026-11-30").param("to", "2026-12-01"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.zone").value("Europe/Kyiv"))
                .andExpect(jsonPath("$.days.length()").value(0));
        verify(calendarService).calendar(eq(new HandoverService.Actor(11, "DOCTOR")), eq(id),
                eq(java.time.LocalDate.of(2026, 11, 30)), eq(java.time.LocalDate.of(2026, 12, 1)));
        mvc.perform(get("/api/handovers/departments/" + id + "/calendar")
                .with(user("nurse").roles("NURSE"))
                .param("from", "2026-11-30").param("to", "2026-12-01")).andExpect(status().isForbidden());
    }

    @Test
    void patientPprCommandUsesSessionActorAndReturnsCanonicalState() throws Exception {
        HandoverPatientPprService patientPpr = context.getBean(HandoverPatientPprService.class);
        when(patientPpr.change(any(), eq(id), eq(101L), any())).thenReturn(
                new HandoverPatientPprService.State(id, 101L, true, "Під наглядом", 1, 11,
                        "DOCTOR", java.time.Instant.parse("2026-12-01T07:05:00Z")));
        mvc.perform(put("/api/handovers/departments/" + id + "/ppr/101")
                .with(user("doctor").roles("DOCTOR")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"action\":\"SET\",\"comment\":\"Під наглядом\",\"expectedVersion\":0,"
                        + "\"requestKey\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.version").value(1));
        verify(patientPpr).change(eq(new HandoverService.Actor(11, "DOCTOR")), eq(id), eq(101L),
                org.mockito.ArgumentMatchers.argThat(value -> "SET".equals(value.action())
                        && "Під наглядом".equals(value.comment())));
        mvc.perform(put("/api/handovers/departments/" + id + "/ppr/101")
                .with(user("nurse").roles("NURSE")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"action\":\"SET\",\"comment\":\"X\",\"expectedVersion\":0,"
                        + "\"requestKey\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void legacyListScopedPprWriteIsRetiredExplicitly() throws Exception {
        mvc.perform(put("/api/handovers/ppr/lists/" + id)
                .with(user("doctor").roles("DOCTOR")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestKey\":\"" + UUID.randomUUID() + "\",\"expectedSourceVersion\":0,"
                        + "\"active\":true,\"reason\":\"legacy\",\"departmentId\":\"" + id + "\"}"))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("ENDPOINT_REMOVED"));
    }

    @Test
    void handoverPprProjectionUsesSessionActorAndReportsFrozenRevision() throws Exception {
        HandoverPprViewService pprView = context.getBean(HandoverPprViewService.class);
        when(pprView.view(any(), eq(id), eq(2))).thenReturn(new HandoverPprViewService.View(
                id, 2, id, true, java.time.Instant.parse("2026-12-01T07:00:00Z"),
                java.util.List.of(new HandoverPprViewService.Patient(101, "Синтетичний", true,
                        "Під наглядом", 1, java.time.Instant.parse("2026-12-01T07:05:00Z"), 11, "DOCTOR"))));
        mvc.perform(get("/api/handovers/" + id + "/ppr").param("revision", "2")
                .with(user("doctor").roles("DOCTOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.frozen").value(true))
                .andExpect(jsonPath("$.patients[0].comment").value("Під наглядом"));
        verify(pprView).view(eq(new HandoverService.Actor(11, "DOCTOR")), eq(id), eq(2));
        mvc.perform(get("/api/handovers/" + id + "/ppr").param("revision", "2")
                .with(user("nurse").roles("NURSE"))).andExpect(status().isForbidden());
    }

    @Test
    void noShowUsesExplicitTypeAndActualSessionActor() throws Exception {
        when(recipients.noShow(any(), eq(id), any())).thenReturn(new HandoverService.Result(id, 8, 1, "AWAITING_ACCEPTANCE"));
        mvc.perform(post("/api/handovers/" + id + "/exceptions").with(user("doctor").roles("DOCTOR"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"NO_SHOW\",\"mutation\":" + mutationBody()
                        + ",\"reason\":\"Explicit no-show report\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/handovers/" + id + "/exceptions").with(user("doctor").roles("DOCTOR"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"OTHER\",\"mutation\":" + mutationBody()
                        + ",\"reason\":\"Not a no-show\"}")).andExpect(status().isBadRequest());
        verify(recipients).noShow(eq(new HandoverService.Actor(11, "DOCTOR")), eq(id),
                org.mockito.ArgumentMatchers.argThat(value -> value.type().equals("NO_SHOW")));
    }

    @Test
    void reassignmentUsesLiveHeadIdentityAndReturnsAggregateVersion() throws Exception {
        when(recipients.assign(any(), eq(id), any())).thenReturn(new HandoverService.Result(id, 9, 1, "AWAITING_ACCEPTANCE"));
        mvc.perform(post("/api/handovers/" + id + "/recipient-assignments")
                .with(user("head").roles("HEAD_OF_DEPARTMENT")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"mutation\":" + mutationBody() + ",\"doctorId\":22,\"reason\":\"Temporary responsibility\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(9));
        verify(recipients).assign(eq(new HandoverService.Actor(12, "HEAD_OF_DEPARTMENT")), eq(id),
                org.mockito.ArgumentMatchers.argThat(value -> value.doctorId() == 22));
    }

    @Test
    void noShowAndAssignmentRejectNurseAndAnonymousHistoryRead() throws Exception {
        mvc.perform(post("/api/handovers/" + id + "/exceptions").with(user("nurse").roles("NURSE"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"NO_SHOW\",\"mutation\":" + mutationBody()
                        + ",\"reason\":\"No-show\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/handovers/" + id + "/recipient-assignments").with(user("nurse").roles("NURSE"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"mutation\":" + mutationBody()
                        + ",\"doctorId\":22,\"reason\":\"Temporary\"}")).andExpect(status().isForbidden());
        mvc.perform(get("/api/handovers/" + id + "/exceptions")).andExpect(status().isUnauthorized());
        verifyNoInteractions(recipients);
    }
}
