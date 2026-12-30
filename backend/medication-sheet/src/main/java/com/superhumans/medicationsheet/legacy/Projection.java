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

    public static final class InvalidRoute extends Invalid {
        private final int document;
        private final int row;
        private final boolean missing;

        public InvalidRoute(int document, int row, boolean missing) {
            super("medicineMethod");
            this.document = document;
            this.row = row;
            this.missing = missing;
        }

        public int document() { return document; }
        public int row() { return row; }
        public boolean missing() { return missing; }
    }

    private static String method(JsonNode raw, int document, int row) {
        boolean absent = raw == null || raw.isNull();
        if (!absent && (!raw.isString() || raw.asString().length() > 255)) {
            throw new InvalidRoute(document, row, false);
        }
        String key = absent ? "" : routeKey(raw.asString());
        String canonical = ROUTES.get(key);
        if (canonical == null) throw new InvalidRoute(document, row, key.isEmpty());
        return canonical;
    }
    public static void require(boolean ok, String field) {
        if (!ok) throw new Invalid(field);
    }
    interface Sink {
        void insert(String table, String columns, Object... values) throws SQLException;
    }
    private static String text(JsonNode obj, String key, int max) {
        JsonNode n = obj.get(key);
        if (n == null || n.isNull()) return null;
        require(n.isTextual() && n.textValue().length() <= max, key);
        return n.textValue();
    }
    private static boolean flag(JsonNode obj, String key) {
        require(obj.path(key).isBoolean(), key);
        return obj.get(key).booleanValue();
    }
    private static LocalDate date(JsonNode day, Set<LocalDate> dates) {
        LocalDate d;
        try { d = LocalDate.parse(day.path("date").asText()); }
        catch (java.time.DateTimeException e) { throw new Invalid("date"); }
        require(d.getYear() >= 1 && d.getYear() <= 9999 && dates.add(d), "duplicate/invalid date");
        return d;
    }
    private static String value(JsonNode node, String key) {
        String s = text(node,key,50);
        return s == null || s.isBlank() ? null : s.strip();
    }
    private static Integer number(String s, int min, int max, String key) {
        if (s == null) return null;
        require(s.matches("[0-9]{1,4}"),key);
        int v = Integer.parseInt(s);
        require(v >= min && v <= max,key);
        return v;
    }
    private static BigDecimal temperature(String s) {
        if (s == null) return null;
        require(s.matches("[0-9]{2}([.,][0-9])?"),"temperature");
        BigDecimal v = new BigDecimal(s.replace(',','.'));
        require(v.compareTo(BigDecimal.valueOf(34)) >= 0 && v.compareTo(BigDecimal.valueOf(42)) <= 0,"temperature");
        return v;
    }

    static void project(LegacySheetReader.Sheet sheet, LegacyImport.Key key, String list, Sink sink) throws SQLException {
        require(!sheet.busy(), "busy/unknown status");
        require(sheet.created() != null && (sheet.name() == null || sheet.name().length() <= 255), "header");
        sink.insert("prescription_lists","id,patient_id,document_name,status,created_at",
                list,key.patient(),sheet.name(),sheet.status(),sheet.created().truncatedTo(java.time.temporal.ChronoUnit.MICROS));
        int order = 0;
        for (JsonNode row : LegacySheetReader.parse(sheet.details())) {
            String name = text(row,"medicineName",500);
            require(name != null && !name.isBlank(),"medicineName");
            String method = method(row.get("medicineMethod"), key.document(), order + 1);
            String item = id();
            sink.insert("prescription_items","id,list_id,medicine_name,medicine_method,regime,status,sort_order",
                    item,list,name,method,text(row,"regime",255),text(row,"status",32),order++);
            Set<LocalDate> dates = new HashSet<>();
            for (JsonNode day : row.get("medicineDetails")) {
                String dayId = id();
                sink.insert("prescription_item_days","id,item_id,day_date",dayId,item,date(day,dates));
                for (String period : PERIODS) {
                    JsonNode p = day.path(period);
                    require(p.isObject(),"missing medication period");
                    sink.insert("prescription_day_parts",
                            "id,day_id,period,dose,is_planned,is_planned_finished,is_completed,is_completed_finished,doctor_name,nurse_name",
                            id(),dayId,period,text(p,"medicineDose",100),flag(p,"isPlanned"),
                            flag(p,"isPlannedAndFinished"),flag(p,"isCompleted"),flag(p,"isCompletedAndFinished"),
                            text(p,"doctorName",255),text(p,"nurseName",255));
                }
            }
        }
        JsonNode days = LegacySheetReader.parse(sheet.vitals()).path("vitalList");
        if (days.isEmpty()) return;
        String vital = id();
        sink.insert("vital_sign_lists","id,prescription_list_id",vital,list);
        Set<LocalDate> dates = new HashSet<>();
        for (JsonNode day : days) {
            String dayId = id();
            sink.insert("vital_sign_days","id,vital_list_id,day_date",dayId,vital,date(day,dates));
            for (String period : PERIODS) {
                JsonNode p = day.path(period);
                if (p.isMissingNode() && (period.equals("day") || period.equals("night"))) continue;
                require(p.isObject(),"missing vital period");
                String bp = value(p,"bloodPressure");
                String[] pair = bp == null ? new String[]{null,null} : bp.split("\\s*/\\s*",-1);
                require(pair.length == 2,"bloodPressure");
                sink.insert("vital_sign_entries","id,day_id,period,temperature,systolic_bp,diastolic_bp,spo2,pulse,stool,pain_score",
                        id(),dayId,period,temperature(value(p,"temperature")),
                        number(pair[0],50,250,"systolic"),number(pair[1],30,150,"diastolic"),
                        number(value(p,"saturation"),50,100,"saturation"),number(value(p,"pulse"),0,300,"pulse"),
                        text(p,"poop",50),number(value(p,"pain"),0,10,"pain"));
            }
        }
    }

    static String id() { return UUID.randomUUID().toString(); }
}
