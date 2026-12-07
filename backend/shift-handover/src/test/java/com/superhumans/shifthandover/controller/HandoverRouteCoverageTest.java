package com.superhumans.shifthandover.controller;

import com.superhumans.audit.AuditActionCatalog;
import java.lang.reflect.Constructor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mock.web.MockServletContext;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.context.support.StaticWebApplicationContext;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Handover-local route coverage gate (issue #516).
 *
 * <p>The platform gate runs with {@code app.handover.enabled=false}, so it can only
 * prove the disabled direction (no stale handover rows). This test builds the live
 * Spring {@link RequestMappingHandlerMapping} from the real controllers with mocked
 * collaborators and pins every mutation to canonical Audit v2 actions. Adding or
 * removing a route without updating the registry fails in both directions.
 */
class HandoverRouteCoverageTest {

    private static final String TRANSITION_ROUTE =
            "POST /api/handovers/{id}/{operation:ready|submit|accept|return|withdraw}";

    private static final Map<Class<?>, Object> MOCKS = new LinkedHashMap<>();

    @Test
    void everyMutatingRouteIsMappedOrExplicitlyExcluded() throws Exception {
        Map<String, JsonNode> registry = registry();
        assertThat(registry).hasSize(30);

        for (Map.Entry<String, JsonNode> entry : registry.entrySet()) {
            JsonNode route = entry.getValue();
            boolean actions = route.has("actions");
            boolean excluded = route.has("excluded");
            assertThat(actions ^ excluded)
                    .as("route %s must have either actions or excluded, not both/neither", entry.getKey())
                    .isTrue();
            if (excluded) {
                assertThat(route.get("excluded").asText()).isNotBlank();
                continue;
            }
            assertThat(route.get("actions").size()).isGreaterThanOrEqualTo(1);
            for (JsonNode action : route.get("actions")) {
                var definition = AuditActionCatalog.byCode().get(action.asText());
                assertThat(definition).as("registry action unknown: %s", action.asText()).isNotNull();
                assertThat(definition.module()).isEqualTo("handover");
            }
        }

        assertRoutesInSync(liveRoutes(), registry.keySet());

        JsonNode transition = registry.get(TRANSITION_ROUTE);
        assertThat(transition).as("transition route must stay pinned").isNotNull();
        assertThat(transition.get("actions")).hasSize(5);

        Set<String> referenced = new TreeSet<>();
        registry.values().forEach(route -> route.path("actions")
                .forEach(action -> referenced.add(action.asText())));
        assertThat(referenced).isEqualTo(new TreeSet<>(AuditActionCatalog.forModule("handover").stream()
                .map(definition -> definition.code()).toList()));
    }

    @Test
    void gateDetectsARemovedLiveRouteAndAStaleRegistryEntry() {
        assertThatThrownBy(() -> assertRoutesInSync(
                Set.of("POST /api/handovers/{id}/tasks"),
                Set.of("POST /api/handovers/{id}/tasks", "POST /api/handovers/{id}/removed")))
                .as("a stale registry route must fail")
                .isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> assertRoutesInSync(
                Set.of("POST /api/handovers/{id}/tasks", "POST /api/handovers/{id}/new"),
                Set.of("POST /api/handovers/{id}/tasks")))
                .as("an uncovered live route must fail")
                .isInstanceOf(AssertionError.class);
    }

    private static void assertRoutesInSync(Set<String> liveRoutes, Set<String> registryRoutes) {
        assertThat(registryRoutes).as("mutating route without coverage entry")
                .containsAll(liveRoutes);
        assertThat(liveRoutes).as("stale registry route (no such endpoint)")
                .containsAll(registryRoutes);
    }

    private static Map<String, JsonNode> registry() throws Exception {
        try (var stream = HandoverRouteCoverageTest.class
                .getResourceAsStream("/audit-handover-route-coverage.json")) {
            assertThat(stream).as("handover route registry present").isNotNull();
            JsonNode root = new ObjectMapper().readTree(stream);
            assertThat(root.get("version").asInt()).isEqualTo(1);
            Map<String, JsonNode> byRoute = new LinkedHashMap<>();
            for (JsonNode entry : root.get("routes")) {
                String key = entry.get("method").asText() + " " + entry.get("path").asText();
                assertThat(byRoute.put(key, entry)).as("duplicate registry route %s", key).isNull();
            }
            return byRoute;
        }
    }

    private static Set<String> liveRoutes() throws Exception {
        TestHandlerMapping mapping = new TestHandlerMapping();
        StaticWebApplicationContext context = new StaticWebApplicationContext();
        context.setServletContext(new MockServletContext());
        mapping.setApplicationContext(context);
        mapping.afterPropertiesSet();
        for (Class<?> controller : controllerClasses()) {
            mapping.detect(instantiate(controller));
        }

        Set<String> routes = new TreeSet<>();
        for (Map.Entry<RequestMappingInfo, ?> entry : mapping.getHandlerMethods().entrySet()) {
            RequestMappingInfo info = entry.getKey();
            Set<String> paths = new TreeSet<>();
            if (info.getPatternsCondition() != null) {
                paths.addAll(info.getPatternsCondition().getPatterns());
            }
            if (info.getPathPatternsCondition() != null) {
                info.getPathPatternsCondition().getPatterns()
                        .forEach(pattern -> paths.add(pattern.getPatternString()));
            }
            for (RequestMethod method : info.getMethodsCondition().getMethods()) {
                if (method != RequestMethod.POST && method != RequestMethod.PUT
                        && method != RequestMethod.PATCH && method != RequestMethod.DELETE) {
                    continue;
                }
                for (String path : paths) {
                    if (path.startsWith("/api/handovers")) {
                        routes.add(method.name() + " " + path);
                    }
                }
            }
        }
        return routes;
    }

    private static List<Class<?>> controllerClasses() throws Exception {
        try (Stream<Path> files = Files.list(controllerSourceDirectory())) {
            return files.filter(path -> path.getFileName().toString().endsWith("Controller.java"))
                    .sorted()
                    .map(HandoverRouteCoverageTest::loadController)
                    .toList();
        }
    }

    private static Class<?> loadController(Path path) {
        String name = path.getFileName().toString().replace(".java", "");
        try {
            return Class.forName("com.superhumans.shifthandover.controller." + name);
        } catch (ClassNotFoundException exception) {
            throw new IllegalStateException("Cannot load controller " + name, exception);
        }
    }

    private static Path controllerSourceDirectory() {
        Path module = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        Path candidate = module.resolve("src/main/java/com/superhumans/shifthandover/controller");
        if (Files.isDirectory(candidate)) {
            return candidate;
        }
        Path root = module;
        while (root != null && !Files.exists(root.resolve("common/pom.xml"))) {
            root = root.getParent();
        }
        if (root == null) {
            throw new IllegalStateException("Backend repository root not found");
        }
        return root.resolve("backend/shift-handover/src/main/java/com/superhumans/shifthandover/controller");
    }

    private static Object instantiate(Class<?> type) throws Exception {
        Constructor<?> constructor = Arrays.stream(type.getDeclaredConstructors())
                .max(Comparator.comparingInt(Constructor::getParameterCount))
                .orElseThrow();
        Object[] arguments = Arrays.stream(constructor.getParameterTypes())
                .map(parameter -> MOCKS.computeIfAbsent(parameter, HandoverRouteCoverageTest::mockOf))
                .toArray();
        constructor.setAccessible(true);
        return constructor.newInstance(arguments);
    }

    private static Object mockOf(Class<?> type) {
        return Mockito.mock(type);
    }

    /** Exposes the protected MVC detection hook without a full application context. */
    private static final class TestHandlerMapping extends RequestMappingHandlerMapping {
        void detect(Object handler) {
            detectHandlerMethods(handler);
        }
    }
}