package com.superhumans.equipment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class EquipmentBuildFilterTest {

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private EquipmentFeatureGate enabledGate() {
        return new EquipmentFeatureGate(new EquipmentProvenance.Decision(
                true, EquipmentProvenance.BRANCH_REF, SHA, "OK"));
    }

    private EquipmentFeatureGate disabledGate() {
        return new EquipmentFeatureGate(new EquipmentProvenance.Decision(
                false, EquipmentProvenance.BRANCH_REF, "", "METADATA_OFF"));
    }

    private boolean passes(EquipmentFeatureGate gate, String path, String header) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        if (header != null) {
            request.addHeader(EquipmentBuildFilter.BUILD_SHA_HEADER, header);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean(false);
        new EquipmentBuildFilter(gate).doFilter(request, response,
                (req, res) -> chainCalled.set(true));
        return chainCalled.get();
    }

    @Test
    void acceptsOnlyTheMatchingBuildShaOnEquipmentRoutes() throws Exception {
        assertThat(passes(enabledGate(), "/api/equipment-checks/catalog", SHA)).isTrue();
        assertThat(passes(enabledGate(), "/api/equipment-checks/catalog", null)).isFalse();
        assertThat(passes(enabledGate(), "/api/equipment-checks/catalog", "other")).isFalse();
    }

    @Test
    void ignoresOtherRoutesAndTheDisabledGate() throws Exception {
        assertThat(passes(enabledGate(), "/api/users/me", null)).isTrue();
        assertThat(passes(disabledGate(), "/api/equipment-checks/catalog", null)).isTrue();
    }
}