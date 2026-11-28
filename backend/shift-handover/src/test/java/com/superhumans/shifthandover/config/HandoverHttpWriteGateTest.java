package com.superhumans.shifthandover.config;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.superhumans.shifthandover.controller.HandoverExceptionHandler;
import com.superhumans.shifthandover.controller.HandoverSourceChangeController;
import com.superhumans.shifthandover.service.HandoverFailure;
import com.superhumans.shifthandover.service.HandoverSourceChangeService;
import com.superhumans.shifthandover.service.HandoverUserContext;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** HTTP error/read-only contract only; standalone MVC does not prove method security. */
class HandoverHttpWriteGateTest {
    @Test
    void emergencyGatePreservesReadsAndReturnsStructuredMutationFailure() throws Exception {
        var service = mock(HandoverSourceChangeService.class);
        var users = mock(HandoverUserContext.class);
        when(service.list(any(), any(UUID.class))).thenReturn(List.of());
        var mvc = MockMvcBuilders.standaloneSetup(new HandoverSourceChangeController(service, users))
                .setControllerAdvice(new HandoverExceptionHandler())
                .addInterceptors(new HandoverWriteGate(false).interceptor()).build();
        UUID handover = UUID.randomUUID();
        mvc.perform(get("/api/handovers/" + handover + "/source-changes"))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(post("/api/handovers/" + handover + "/source-changes/" + UUID.randomUUID() + "/resolve")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("HANDOVER_WRITES_DISABLED"));
        verify(service, never()).resolve(any(), any(), any(), any());
    }

    @Test
    void sourceChangeConflictUsesHandoverAdviceNotGenericInternalError() throws Exception {
        var service = mock(HandoverSourceChangeService.class);
        var users = mock(HandoverUserContext.class);
        when(service.resolve(any(), any(), any(), any()))
                .thenThrow(new HandoverFailure(409, "HANDOVER_REVISION_CHANGED", "Synthetic conflict"));
        var mvc = MockMvcBuilders.standaloneSetup(new HandoverSourceChangeController(service, users))
                .setControllerAdvice(new HandoverExceptionHandler()).build();
        mvc.perform(post("/api/handovers/" + UUID.randomUUID() + "/source-changes/" + UUID.randomUUID() + "/resolve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestKey\":\"" + UUID.randomUUID()
                                + "\",\"expectedVersion\":1,\"revision\":1,\"status\":\"DISMISSED\",\"reason\":\"Synthetic\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("HANDOVER_REVISION_CHANGED"));
    }
}
