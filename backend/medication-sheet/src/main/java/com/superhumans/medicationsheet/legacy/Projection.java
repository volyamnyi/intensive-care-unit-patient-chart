package com.superhumans.medicationsheet.legacy;

import tools.jackson.databind.JsonNode;
import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.*;

public final class Projection {
    static final List<String> PERIODS = List.of("morning","day","evening","night");
    private static final Map<String,String> ROUTES = routes();
    private static Map<String,String> routes() {
        try (var in = Projection.class.getResourceAsStream("/legacy-routes.txt")) {
            var routes = new HashMap<String,String>();
            new String(in.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .forEach(route -> routes.put(routeKey(route), route));
            aliases(routes, "Пероральний", "перорально");
            aliases(routes, "Внутрішньовенний", "внутрішньовенно", "в/в");
            aliases(routes, "Внутрішньом’язовий", "внутрішньом’язово", "в/м");
            aliases(routes, "Підшкірний", "підшкірно", "п/ш");
            aliases(routes, "Сублінгвальний", "сублінгвально");
            aliases(routes, "Ректальний", "ректально");
            aliases(routes, "Інгаляційний", "інгаляційно");
            aliases(routes, "Внутрішньошкірний", "внутрішньошкірно");
            aliases(routes, "Назальний (інтраназальний)", "назальний", "інтраназальний", "інтраназально");
            aliases(routes, "Вагінальний", "вагінально");
            aliases(routes, "Букальний (защічний)", "букальний", "букально");
            return Map.copyOf(routes);
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    private static void aliases(Map<String,String> routes, String canonical, String... variants) {
        if (!canonical.equals(routes.get(routeKey(canonical)))) throw new IllegalStateException("Missing canonical route");
        for (String variant : variants) {
            String existing = routes.putIfAbsent(routeKey(variant), canonical);
            if (existing != null && !existing.equals(canonical)) throw new IllegalStateException("Ambiguous route");
        }
    }

    // Only whole-field matches. A suffix may carry administration instructions.
    private static String routeKey(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT)
                .replaceAll("['ʼ‘]", "’").replaceAll("(?U)\\s+", " ").strip().replaceAll(" */ *", "/");
    }

    public static class Invalid extends RuntimeException {
        Invalid(String reason) { super(reason); }
    }

    public static final String PENDING_ROUTE = "Потребує уточнення";

    private static String method(JsonNode raw) {
        if (raw == null || !raw.isString() || raw.asString().length() > 255) return PENDING_ROUTE;
        return ROUTES.getOrDefault(routeKey(raw.asString()), PENDING_ROUTE);
    }

    public static void require(boolean ok, String field) {
        if (!ok) throw new Invalid(field);
    }
    interface Sink {
        void insert(String table, String columns, Object... values) throws SQLException;
    }
    // Conversion is best effort. The ledger always keeps the unmodified source strings.
    private boolean partial;
    private <T> T archived() {
        partial = true;
        return null;
    }

    private JsonNode parse(String source) {
        try { return LegacySheetReader.parse(source); }
        catch (SQLException malformed) { return archived(); }
    }

    private String fit(String s, int max) {
        return s == null || s.length() <= max ? s : archived();
    }

    private String text(JsonNode obj, String key, int max) {
        JsonNode n = obj.path(key);
        if (n.isMissingNode() || n.isNull()) return null;
        if (n.isString() || n.isNumber() || n.isBoolean()) return fit(n.asString(),max);
        return archived();
    }

    private Boolean flag(JsonNode obj, String key) {
        JsonNode n = obj.path(key);
        if (n.isBoolean()) return n.booleanValue();
        if (n.isNumber() || n.isString()) {
            String s = n.asString().strip();
            if ("1".equals(s) || "true".equalsIgnoreCase(s)) return true;
            if ("0".equals(s) || "false".equalsIgnoreCase(s)) return false;
        }
        return archived();
    }

    private LocalDate date(JsonNode day, Set<LocalDate> dates) {
        try {
            String raw = day.path("date").asText().strip();
            LocalDate d = raw.contains("T") ? java.time.LocalDateTime.parse(raw,java.time.format.DateTimeFormatter.ISO_DATE_TIME).toLocalDate()
                    : LocalDate.parse(raw);
            if (d.getYear() > 0 && d.getYear() <= 9999 && dates.add(d)) return d;
        } catch (java.time.DateTimeException ignored) { }
        return archived();
    }

    private Integer number(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try { return Integer.valueOf(raw.strip()); }
        catch (NumberFormatException ignored) { return archived(); }
    }

    private BigDecimal temperature(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String s = raw.strip().replace(',','.');
        if (!s.matches("[+-]?[0-9]+(\\.[0-9]+)?")) return archived();
        BigDecimal v = new BigDecimal(s).stripTrailingZeros();
        if (v.scale() > 1 || v.abs().compareTo(BigDecimal.valueOf(1000)) >= 0) return archived();
        return v.setScale(1);
    }

    record Result(boolean partial, boolean close) {}

    static Result project(LegacySheetReader.Sheet sheet, LegacyImport.Key key, String list,
                          boolean archiveAsFinished, Sink sink) throws SQLException {
        Projection p = new Projection();
        boolean unknown = sheet.busy();
        String status = archiveAsFinished || unknown ? "Finished" : sheet.status();
        String name = p.fit(sheet.name(),255);
        if (sheet.created() == null) {
            p.partial = true;
            sink.insert("prescription_lists","id,patient_id,document_name,status",list,key.patient(),name,status);
        } else {
            sink.insert("prescription_lists","id,patient_id,document_name,status,created_at",
                    list,key.patient(),name,status,sheet.created().truncatedTo(java.time.temporal.ChronoUnit.MICROS));
        }
        boolean headerPartial = p.partial || unknown;
        p.partial = false;
        p.medicines(sheet.details(),list,sink);
        boolean close = unknown || p.partial;
        p.vitals(sheet.vitals(),list,sink);
        return new Result(headerPartial || p.partial,close);
    }

    private void medicines(String source, String list, Sink sink) throws SQLException {
        JsonNode rows = parse(source);
        if (rows == null || !rows.isArray()) { partial = true; return; }
        int order = 0;
        for (JsonNode row : rows) {
            int index = order++;
            String name = text(row,"medicineName",500);
            if (name == null || name.isBlank()) { partial = true; continue; }
            String item = id();
            sink.insert("prescription_items","id,list_id,medicine_name,medicine_method,regime,status,sort_order",
                    item,list,name,method(row.get("medicineMethod")),text(row,"regime",255),text(row,"status",32),index);
            JsonNode days = row.path("medicineDetails");
            if (!days.isArray()) { partial = true; continue; }
            Set<LocalDate> dates = new HashSet<>();
            for (JsonNode day : days) {
                LocalDate date = date(day,dates);
                if (date == null) continue;
                String dayId = id();
                sink.insert("prescription_item_days","id,item_id,day_date",dayId,item,date);
                for (String period : PERIODS) {
                    JsonNode p = day.path(period);
                    if (!p.isObject()) {
                        if (!p.isMissingNode() && !p.isNull()) partial = true;
                        continue;
                    }
                    sink.insert("prescription_day_parts",
                            "id,day_id,period,dose,is_planned,is_planned_finished,is_completed,is_completed_finished,doctor_name,nurse_name",
                            id(),dayId,period,text(p,"medicineDose",100),flag(p,"isPlanned"),
                            flag(p,"isPlannedAndFinished"),flag(p,"isCompleted"),flag(p,"isCompletedAndFinished"),
                            text(p,"doctorName",255),text(p,"nurseName",255));
                }
            }
        }
    }

    private void vitals(String source, String list, Sink sink) throws SQLException {
        JsonNode root = parse(source);
        if (root == null || root.isNull()) return;
        JsonNode days = root.isArray() ? root : root.path("vitalList");
        if (!days.isArray()) { partial = true; return; }
        if (days.isEmpty()) return;
        String vital = id();
        sink.insert("vital_sign_lists","id,prescription_list_id",vital,list);
        Set<LocalDate> dates = new HashSet<>();
        for (JsonNode day : days) {
            LocalDate date = date(day,dates);
            if (date == null) continue;
            String dayId = id();
            sink.insert("vital_sign_days","id,vital_list_id,day_date",dayId,vital,date);
            for (String period : PERIODS) {
                JsonNode p = day.path(period);
                if (!p.isObject()) {
                    if (!p.isMissingNode() && !p.isNull()) partial = true;
                    continue;
                }
                String bp = text(p,"bloodPressure",100);
                String[] pair = bp == null || bp.isBlank() ? new String[]{null,null} : bp.split("/",-1);
                if (pair.length != 2) { partial = true; pair = new String[]{null,null}; }
                Integer pain = number(text(p,"pain",50));
                if (pain != null && (pain < 0 || pain > 10)) pain = archived(); // SQL CHECK
                sink.insert("vital_sign_entries","id,day_id,period,temperature,systolic_bp,diastolic_bp,spo2,pulse,stool,pain_score",
                        id(),dayId,period,temperature(text(p,"temperature",50)),number(pair[0]),number(pair[1]),
                        number(text(p,"saturation",50)),number(text(p,"pulse",50)),text(p,"poop",50),pain);
            }
        }
    }

    static String id() { return UUID.randomUUID().toString(); }
}
