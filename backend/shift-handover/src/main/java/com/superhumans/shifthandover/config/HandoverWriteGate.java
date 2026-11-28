package com.superhumans.shifthandover.config;

import com.superhumans.shifthandover.service.HandoverFailure;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Operational stop for HTTP mutations without hiding historical evidence. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
public class HandoverWriteGate implements WebMvcConfigurer {
    private static final Set<String> READ_METHODS = Set.of("GET", "HEAD", "OPTIONS");
    private final boolean writesEnabled;

    public HandoverWriteGate(@Value("${app.handover.writes-enabled:true}") boolean writesEnabled) {
        this.writesEnabled = writesEnabled;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor()).addPathPatterns("/api/handovers", "/api/handovers/**");
    }

    public HandlerInterceptor interceptor() {
        return new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                if (!writesEnabled && !READ_METHODS.contains(request.getMethod())) {
                    throw new HandoverFailure(503, "HANDOVER_WRITES_DISABLED",
                            "Записи передачі зміни тимчасово зупинено. Читання та історія залишаються доступними.");
                }
                return true;
            }
        };
    }
}
