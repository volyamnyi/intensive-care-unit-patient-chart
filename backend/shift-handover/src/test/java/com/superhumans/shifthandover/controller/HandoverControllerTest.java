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
import com.superhumans.shifthandover.service.HandoverUserContext;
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
    private final UUID id = UUID.randomUUID();

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableMethodSecurity
    static class Config {
        @Bean HandoverService service() { return mock(HandoverService.class); }
        @Bean UserRepository users() { return mock(UserRepository.class); }
        @Bean HandoverController controller(HandoverService service, UserRepository users) {
            return new HandoverController(service, new HandoverUserContext(users));
        }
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
        when(users.findByLogin("doctor")).thenReturn(Optional.of(User.builder()
                .id(11L).login("doctor").role(UserRole.DOCTOR).deleted(false).build()));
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
}
