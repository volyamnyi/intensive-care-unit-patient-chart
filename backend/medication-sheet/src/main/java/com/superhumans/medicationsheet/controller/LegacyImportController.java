package com.superhumans.medicationsheet.controller;

import com.superhumans.audit.AuditRequestContext;
import com.superhumans.medicationsheet.legacy.LegacyImport.Progress;
import com.superhumans.medicationsheet.legacy.Projection;
import com.superhumans.medicationsheet.service.LegacyImportService;
import com.superhumans.util.AuthUsers;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

@RestController
@RequestMapping("/api/admin/legacy-prescriptions")
public class LegacyImportController {
    private final LegacyImportService imports;

    public LegacyImportController(LegacyImportService imports) {
        this.imports = imports;
    }

    public record Request(String scope, String token, Boolean background) {
        public Request(String scope, String token) { this(scope,token,false); }
    }

    // Keep only aggregate reports, never sheets, sessions or credentials.
    private static final class Job {
        final long owner;
        volatile Progress progress;
        volatile ResponseEntity<?> result;
        Job(long owner) { this.owner = owner; }
    }

    private final Map<UUID,Job> jobs = new LinkedHashMap<>();

    private ResponseEntity<?> accepted(UUID id, Job job) {
        Progress snapshot = job.progress;
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).body(
                snapshot == null ? Map.of("jobId",id) : Map.of("jobId",id,"progress",snapshot));
    }

    @GetMapping("/jobs/{id}")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<?> status(@PathVariable UUID id, Authentication auth) {
        Job job;
        synchronized (jobs) { job = jobs.get(id); }
        Long owner = AuthUsers.idOrNull(auth);
        if (job == null || owner == null || job.owner != owner.longValue()) {
            return error(404,"Статус операції недоступний. Перевірте журнал імпорту.");
        }
        return job.result == null ? accepted(id,job) : job.result;
    }

    private ResponseEntity<?> start(long user, Authentication auth, Request request) {
        UUID id = UUID.randomUUID();
        Job job = new Job(user);
        synchronized (jobs) {
            if (jobs.values().stream().anyMatch(j -> j.result == null)) {
                return error(409,"Інша операція імпорту ще триває. Дочекайтеся її завершення.");
            }
            if (jobs.size() >= 64) jobs.remove(jobs.keySet().iterator().next());
            jobs.put(id,job);
        }
        var audit = AuditRequestContext.current();
        var security = SecurityContextHolder.createEmptyContext();
        security.setAuthentication(auth);
        try {
            Thread.ofVirtual().name("legacy-import-" + id).start(() -> {
                try (var ignored = AuditRequestContext.install(audit)) {
                    SecurityContextHolder.setContext(security);
                    job.result = respond(() -> imports.execute(request.scope(),request.token(),user,
                            snapshot -> job.progress = snapshot));
                } finally {
                    SecurityContextHolder.clearContext();
                    if (job.result == null) job.result = error(503,"Операцію перервано. Перевірте журнал імпорту.");
                }
            });
        } catch (RuntimeException e) {
            synchronized (jobs) { jobs.remove(id); }
            return error(503,"Не вдалося запустити фонову операцію.");
        }
        return accepted(id,job);
    }

    @PostMapping("/preview")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<?> preview(@RequestBody Request request, Authentication auth) {
        return handle(request, auth, false);
    }

    @PostMapping("/apply")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<?> apply(@RequestBody Request request, Authentication auth) {
        return handle(request, auth, true);
    }

    @GetMapping("/history")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<?> history() {
        return respond(imports::history);
    }

    private ResponseEntity<?> handle(Request request, Authentication auth, boolean apply) {
        Long user = AuthUsers.idOrNull(auth);
        if (user == null || user <= 0) return error(403, "Не вдалося визначити адміністратора.");
        String scope = request.scope();
        if (scope == null || !(scope.equals("all") || (scope.matches("(sheet|patient)=[1-9][0-9]{0,9}")
                && Long.parseLong(scope.substring(scope.indexOf('=')+1)) <= Integer.MAX_VALUE))) {
            return error(400, "Перевірте ідентифікатор пацієнта або листка.");
        }
        if (apply ? request.token() == null || !request.token().matches("[0-9a-f]{64}") : request.token() != null) {
            return error(400, "Спочатку виконайте попередній перегляд.");
        }
        if (Boolean.TRUE.equals(request.background())) return start(user,auth,request);
        return respond(() -> imports.execute(scope,request.token(),user));
    }

    private ResponseEntity<?> respond(Supplier<?> action) {
        try {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(action.get());
        } catch (Projection.Invalid e) {
            String message = switch (e.getMessage()) {
                case "stale preview" -> "Дані змінилися. Виконайте попередній перегляд ще раз.";
                case "empty selection" -> "За цим запитом листків не знайдено.";
                case "expected llp v4" -> "Для імпорту потрібна схема ЛЛП версії 4.";
                default -> "Не вдалося підтвердити цілісність запису в Supercare. Зміни не збережено.";
            };
            return error(409, message);
        } catch (RuntimeException e) {
            for (Throwable cause = e; cause != null; cause = cause.getCause()) {
                if (cause instanceof java.sql.SQLException sql) {
                    if ((sql.getErrorCode() == 2627 || sql.getErrorCode() == 2601)
                            && String.valueOf(sql.getMessage()).contains("llp_import.legacy_sheet")) {
                        return error(503,"Перевірте встановлення in-place.sql для оновлення листків за ID.");
                    }
                    if (sql.getErrorCode() == 52030) {
                        return error(503, "Для імпорту з уточненням способу введення установіть оновлення route-review.sql.");
                    }
                    if (sql.getErrorCode() == 208) {
                        String detail = String.valueOf(sql.getMessage());
                        if (detail.contains("llp_import.legacy_sheet")) {
                            return error(503, "У базі ЛЛП немає журналу імпорту. Перевірте встановлення llp_import.legacy_sheet.");
                        }
                        if (detail.contains("dbo.MedicineList")) {
                            return error(503, "У базі ЛЛП не знайдено старих таблиць dbo.MedicineList або dbo.MedicineListItem.");
                        }
                    }
                    if (sql.getErrorCode() == 229) {
                        return error(503, "Обліковий запис підключення ЛЛП не має потрібних прав на таблиці імпорту.");
                    }
                    if (sql.getErrorCode() == 207) {
                        if (String.valueOf(sql.getMessage()).contains("revision_id")) {
                            return error(503, "Для повторного імпорту встановіть оновлення revisions.sql.");
                        }
                        return error(503, "Структура таблиць не відповідає схемі імпорту ЛЛП.");
                    }
                }
            }
            return error(503, "Не вдалося завершити операцію. Перевірте доступ до таблиць, журнал і дані джерела.");
        }
    }

    private ResponseEntity<?> error(int status, String message) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("message",message));
    }
}
