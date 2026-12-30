package com.superhumans.medicationsheet.controller;

import com.superhumans.medicationsheet.legacy.Projection;
import com.superhumans.medicationsheet.service.LegacyImportService;
import com.superhumans.util.AuthUsers;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.function.Supplier;

@RestController
@RequestMapping("/api/admin/legacy-prescriptions")
public class LegacyImportController {
    private final LegacyImportService imports;

    public LegacyImportController(LegacyImportService imports) {
        this.imports = imports;
    }

    public record Request(String scope, String token) {}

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
        return respond(() -> imports.execute(scope, request.token(), user));
    }

    private ResponseEntity<?> respond(Supplier<?> action) {
        try {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(action.get());
        } catch (Projection.InvalidRoute e) {
            String reason = e.missing() ? "спосіб введення не вказано" : "спосіб введення не розпізнано";
            return error(409, "Листок №" + e.document() + ", рядок " + e.row() + " — " + reason
                    + ". Звірте поле «Спосіб введення» у старому листку. Вибірку не імпортовано.");
        } catch (Projection.Invalid e) {
            String message = switch (e.getMessage()) {
                case "stale preview" -> "Дані змінилися. Виконайте попередній перегляд ще раз.";
                case "another open sheet" -> "У пацієнта вже є відкритий листок або у вибірці їх кілька.";
                case "busy/unknown status" -> "Листок редагується або має невідомий статус.";
                case "empty selection" -> "За цим запитом листків не знайдено.";
                case "changed legacy sheet" -> "Джерело змінилося після імпорту. Звірте листки вручну.";
                case "missing or deleted target" -> "Раніше перенесений листок відсутній або видалений.";
                case "expected llp v4" -> "Для імпорту потрібна схема ЛЛП версії 4.";
                default -> "Дані листка не пройшли перевірку. Звірте їх зі старою версією.";
            };
            return error(409, message);
        } catch (RuntimeException e) {
            for (Throwable cause = e; cause != null; cause = cause.getCause()) {
                if (cause instanceof java.sql.SQLException sql) {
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
