package com.superhumans.equipment;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Rejects mixed frontend/backend builds for the equipment API. A frontend
 * built on the verified branch sends its build SHA in
 * {@value #BUILD_SHA_HEADER}; the backend accepts the request only when that
 * SHA equals its own provenance SHA. The check applies to every role.
 */
@Component
public class EquipmentBuildFilter extends OncePerRequestFilter {

    public static final String BUILD_SHA_HEADER = "X-Equipment-Build-Sha";

    private final EquipmentFeatureGate gate;

    /**
     * Controller slices that scan this filter do not necessarily import the
     * gate component; fall back to the same process-wide provenance decision.
     */
    @Autowired
    public EquipmentBuildFilter(ObjectProvider<EquipmentFeatureGate> gateProvider) {
        this(gateProvider.getIfAvailable(
                () -> new EquipmentFeatureGate(EquipmentProvenance.current())));
    }

    EquipmentBuildFilter(EquipmentFeatureGate gate) {
        this.gate = gate;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI();
        boolean equipmentPath = path.equals("/api/equipment-checks")
                || path.startsWith("/api/equipment-checks/");
        if (!gate.enabled() || !equipmentPath) {
            filterChain.doFilter(request, response);
            return;
        }
        String buildSha = request.getHeader(BUILD_SHA_HEADER);
        if (buildSha == null || !buildSha.equalsIgnoreCase(gate.buildSha())) {
            response.sendError(HttpServletResponse.SC_CONFLICT,
                    "Equipment build provenance mismatch");
            return;
        }
        filterChain.doFilter(request, response);
    }
}