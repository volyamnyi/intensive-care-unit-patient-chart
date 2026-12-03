package com.superhumans.shifthandover.config;

import static org.junit.jupiter.api.Assertions.*;

import com.superhumans.shifthandover.service.HandoverFailure;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class HandoverWriteGateTest {
    @Test
    void emergencyStopBlocksMutationsButPreservesEvidenceReads() throws Exception {
        var gate = new HandoverWriteGate(false).interceptor();
        for (String method : new String[] {"GET", "HEAD", "OPTIONS"}) {
            assertTrue(gate.preHandle(new MockHttpServletRequest(method, "/api/handovers/h1/history"),
                    new MockHttpServletResponse(), new Object()));
        }
        for (String method : new String[] {"POST", "PUT", "PATCH", "DELETE"}) {
            var error = assertThrows(HandoverFailure.class, () -> gate.preHandle(
                    new MockHttpServletRequest(method, "/api/handovers/h1"), new MockHttpServletResponse(), new Object()));
            assertEquals(503, error.status());
            assertEquals("HANDOVER_WRITES_DISABLED", error.code());
        }
    }

    @Test
    void enabledGateDoesNotReplaceServiceAuthorization() throws Exception {
        assertTrue(new HandoverWriteGate(true).interceptor().preHandle(
                new MockHttpServletRequest("POST", "/api/handovers/h1/submit"), new MockHttpServletResponse(), new Object()));
    }
}
