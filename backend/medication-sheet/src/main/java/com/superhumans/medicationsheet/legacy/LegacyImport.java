package com.superhumans.medicationsheet.legacy;

import tools.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;
import static com.superhumans.medicationsheet.legacy.Projection.require;

public final class LegacyImport {
    private static final ObjectMapper JSON = tools.jackson.databind.json.JsonMapper.builder()
            .disable(tools.jackson.core.json.JsonWriteFeature.ESCAPE_FORWARD_SLASHES).build();
    public record Run(String time, String actor, int sheets) {}

    // The import extension is optional. EXISTS also handles several revisions of one sheet.
    public static Set<UUID> importedIds(Connection c, long patient) throws SQLException {
        Set<UUID> ids = new HashSet<>();
        try (var ps = c.prepareStatement("""
                SELECT p.id FROM llp.prescription_lists p
                WHERE p.patient_id=? AND p.is_deleted=0 AND EXISTS (
                    SELECT 1 FROM llp_import.legacy_sheet m
                    WHERE m.target_id=p.id AND m.patient_id=p.patient_id)
                """)) {
            ps.setLong(1,patient);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) ids.add(UUID.fromString(rs.getString(1)));
            }
        } catch (SQLException e) {
            if (e.getErrorCode() != 208 || !String.valueOf(e.getMessage()).contains("llp_import.legacy_sheet")) throw e;
        }
        return ids;
    }

    public record ArchivedSheet(UUID id, long patientId, String documentName, LocalDateTime createdAt,
                                boolean hasVitals, int version) {}
    public record ArchivePage(List<ArchivedSheet> sheets, boolean hasMore) {}

    public static ArchivePage archivePage(Connection c, Long patient, int page) throws SQLException {
        final int size = 30;
        var sheets = new ArrayList<ArchivedSheet>();
        String query = """
                SELECT p.id, p.patient_id, p.document_name, p.created_at,
                    CASE WHEN EXISTS (SELECT 1 FROM llp.vital_sign_lists v
                        WHERE v.prescription_list_id=p.id AND v.is_deleted=0) THEN 1 ELSE 0 END, p.version
                FROM llp.prescription_lists p
                WHERE p.status='Finished' AND p.is_deleted=0
                  AND EXISTS (SELECT 1 FROM llp_import.legacy_sheet m
                              WHERE m.target_id=p.id AND m.patient_id=p.patient_id)
                """ + (patient == null ? "" : " AND p.patient_id=? ")
                + " ORDER BY p.created_at DESC,p.id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY";
        try (var ps = c.prepareStatement(query)) {
            int index = 1;
            if (patient != null) ps.setLong(index++, patient);
            ps.setLong(index++, (long) page * size);
            ps.setInt(index, size + 1);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    if (sheets.size() == size) return new ArchivePage(sheets,true);
                    sheets.add(new ArchivedSheet(UUID.fromString(rs.getString(1)),rs.getLong(2),
                            rs.getString(3),rs.getObject(4,LocalDateTime.class),rs.getBoolean(5),rs.getInt(6)));
                }
            }
        }
        return new ArchivePage(sheets,false);
    }

    public static List<Run> history(Connection c) throws SQLException {
        var runs = new ArrayList<Run>();
        try (var ps = c.prepareStatement("""
                SELECT TOP (20) MAX(imported_at), imported_by, COUNT(*)
                FROM llp_import.legacy_sheet
                GROUP BY run_id, imported_by ORDER BY MAX(imported_at) DESC, run_id DESC
                """); var rs = ps.executeQuery()) {
            while (rs.next()) {
                String actor = rs.getString(2);
                runs.add(new Run(rs.getObject(1, LocalDateTime.class).toInstant(ZoneOffset.UTC).toString(),
                        actor.matches("Supercare #[0-9]+") ? actor : "CLI", rs.getInt(3)));
            }
        }
        return runs;
    }

    public record Key(int patient, int document) {}
    public record Update(String id, int version, boolean medicines, boolean vitals, boolean rename) {}
    public record Plan(String token, int skipped, List<Key> pending, Map<Key,Update> updates, Map<String,Integer> rows) {}

    public static Plan run(Connection c, String scope, String token) throws Exception {
        return run(c, scope, token, null);
    }

    public static Plan run(Connection c, String scope, String token, Long actor) throws Exception {
        return run(c, scope, token, actor, null);
    }

    public enum Stage { SCANNING, IMPORTING, COMMITTING }
    public record Progress(Stage stage, int processed, int total) {}

    public interface Audit {
        void previewed(int count) throws SQLException;
        void created(int patient, String id) throws SQLException;
        void updated(int patient, String id) throws SQLException;
    }

    public static Plan run(Connection c, String scope, String token, Long actor, Audit audit) throws Exception {
        return run(c,scope,token,actor,audit,ignored -> {});
    }

    public static Plan run(Connection c, String scope, String token, Long actor, Audit audit,
                           Consumer<Progress> progress) throws Exception {
        require(c.getAutoCommit(),"dedicated connection required");
        c.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
        c.setAutoCommit(false);
        try {
            require("4".equals(scalar(c,"SELECT MAX(schema_version) FROM llp.schema_history")), "expected llp v4");
            Plan plan = preview(c,scope,progress);
            if (token == null) {
                if (audit == null) {
                    c.rollback();
                } else {
                    audit.previewed(plan.pending.size() + plan.skipped);
                    c.commit();
                }
                return plan;
            }
            require(plan.token.equals(token),"stale preview");
            String run = Projection.id();
            int total = plan.pending.size();
            int processed = 0;
            progress.accept(new Progress(Stage.IMPORTING,0,total));
            for (Key key : plan.pending) {
                var sheet = LegacySheetReader.read(c,key.patient,key.document);
                Update update = plan.updates.get(key);
                String target = update == null ? Projection.id() : update.id;
                var rows = new LinkedHashMap<String,List<Object[]>>();
                Projection.project(sheet,key,target,(table,columns,values) ->
                        rows.computeIfAbsent(table+" "+columns, ignored -> new ArrayList<>()).add(values));
                // The database accepts pending routes only for lists with an import ledger entry.
                var header = rows.entrySet().iterator().next();
                require(header.getKey().startsWith("prescription_lists "), "missing list header");
                if (update == null) {
                    insertAndVerify(c, "prescription_lists", header.getKey().split(" ",2)[1], header.getValue());
                } else {
                    replace(c,key,update,header.getValue().getFirst(),actor);
                    rows.keySet().removeIf(group -> !changedSection(update,group));
                }
                rows.remove(header.getKey());
                String archive = archive(sheet);
                if (actor == null) {
                    execute(c,"INSERT INTO llp_import.legacy_sheet "
                        + "(source_id,patient_id,target_id,source_digest,source_json,run_id) VALUES (?,?,?,?,?,?)",
                        key.document,key.patient,target,digest(archive),archive,run);
                } else {
                    execute(c,"INSERT INTO llp_import.legacy_sheet "
                            + "(source_id,patient_id,target_id,source_digest,source_json,run_id,imported_by) VALUES (?,?,?,?,?,?,?)",
                            key.document,key.patient,target,digest(archive),archive,run,"Supercare #"+actor);
                }
                require(archive.equals(scalar(c,"SELECT source_json FROM llp_import.legacy_sheet WHERE target_id=? AND run_id=?",target,run)),
                        "archive mismatch");
                for (var group : rows.entrySet()) {
                    String[] parts = group.getKey().split(" ",2);
                    insertAndVerify(c,parts[0],parts[1],group.getValue());
                }
                if (audit != null) {
                    if (update == null) audit.created(key.patient, target);
                    else audit.updated(key.patient,target);
                }
                // Counts are provisional until the transaction commits and the final report is returned.
                processed++;
                if (processed < total) progress.accept(new Progress(Stage.IMPORTING,processed,total));
            }
            progress.accept(new Progress(Stage.COMMITTING,processed,total));
            c.commit();
            return plan;
        } catch (Exception e) {
            c.rollback();
            throw e;
        }
    }

    // Table and column names are constants from Projection. Limit each IN list
    // and JDBC batch independently of the size of the selected patient history.
    private static void insertAndVerify(Connection c,String table,String columns,List<Object[]> rows) throws SQLException {
        int width = rows.getFirst().length;
        String marks = String.join(",",Collections.nCopies(width,"?"));
        try (var insert = c.prepareStatement("INSERT INTO llp."+table+" ("+columns+") VALUES ("+marks+")")) {
            for (int start=0; start<rows.size(); start+=250) {
                var expected = new LinkedHashMap<String,Object[]>();
                for (var row : rows.subList(start,Math.min(start+250,rows.size()))) {
                    for (int i=0; i<width; i++) insert.setObject(i+1,row[i]);
                    insert.addBatch();
                    expected.put((String)row[0],row);
                }
                insert.executeBatch();
                String ids = String.join(",",Collections.nCopies(expected.size(),"?"));
                String query = "SELECT "+columns+" FROM llp."+table+" WHERE id IN ("+ids+")";
                try (var ps = statement(c,query,expected.keySet().toArray()); var rs = ps.executeQuery()) {
                    while (rs.next()) {
                        var row = expected.remove(rs.getString(1).toLowerCase(Locale.ROOT));
                        require(row != null,"unexpected target row");
                        for (int i=1; i<width; i++) {
                            Object value = row[i];
                            int col = i+1;
                            boolean same = switch (value) {
                                case null -> rs.getObject(col)==null;
                                case Boolean b -> rs.getBoolean(col)==b && !rs.wasNull();
                                case Integer n -> rs.getLong(col)==n && !rs.wasNull();
                                case LocalDate date -> date.equals(rs.getObject(col,LocalDate.class));
                                case LocalDateTime date -> date.equals(rs.getObject(col,LocalDateTime.class));
                                case java.math.BigDecimal n -> rs.getBigDecimal(col)!=null && n.compareTo(rs.getBigDecimal(col))==0;
                                case String str -> columns.split(",")[i].endsWith("_id")
                                        ? str.equalsIgnoreCase(rs.getString(col)) : str.equals(rs.getString(col));
                                default -> false;
                            };
                            require(same,"target mismatch in "+table);
                        }
                    }
                    require(expected.isEmpty(),"missing target rows");
                }
            }
        }
    }

    private static Plan preview(Connection c,String scope,Consumer<Progress> progress) throws Exception {
        String filter = switch(scope.split("=")[0]) {
            case "sheet" -> " WHERE MedicineListID=?";
            case "patient" -> " WHERE PatientRef=?";
            case "all" -> "";
            default -> throw new Projection.Invalid("scope");
        };
        var counts = new TreeMap<String,Integer>();
        List<Key> keys = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT PatientRef,MedicineListID FROM dbo.MedicineList" + filter + " ORDER BY PatientRef,MedicineListCreationDate DESC,MedicineListID DESC")) {
            if (!filter.isEmpty()) ps.setInt(1,Integer.parseInt(scope.split("=")[1]));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Key key = new Key(rs.getInt(1),rs.getInt(2));
                    if (key.patient <= 0 || key.document <= 0) counts.merge("unlinked",1,Integer::sum);
                    keys.add(key);
                }
            }
        }
        require(!keys.isEmpty() || scope.equals("all"),"empty selection");
        var pending = new ArrayList<Key>();
        var updates = new HashMap<Key,Update>();
        StringBuilder fingerprint = new StringBuilder("legacy-v6-archive/").append(c.getCatalog()).append('/').append(scope);
        int scanned = 0;
        for (Key key : keys) {
            progress.accept(new Progress(Stage.SCANNING,scanned++,keys.size()));
            fingerprint.append('/').append(key.patient).append('/').append(key.document);
            if (key.patient <= 0 || key.document <= 0) continue;
            LegacySheetReader.Sheet sheet;
            try {
                sheet = LegacySheetReader.read(c,key.patient,key.document);
            } catch (LegacySheetReader.Unlinked e) {
                counts.merge("unlinked",1,Integer::sum);
                fingerprint.append("/unlinked");
                continue;
            }
            String hash = digest(archive(sheet));
            fingerprint.append('/').append(hash);
            // Compare only the most recent import, including when the source reverts A -> B -> A.
            try (var ps = c.prepareStatement("""
                    SELECT TOP (1) m.revision_id,m.source_digest,m.target_id,p.version,p.is_deleted,
                           p.editing_user_id,m.source_json,p.status,m.patient_id,p.document_name
                    FROM llp_import.legacy_sheet m LEFT JOIN llp.prescription_lists p
                      ON p.id=m.target_id AND p.patient_id=m.patient_id
                    WHERE m.source_id=? ORDER BY m.revision_id DESC
                    """)) {
                ps.setInt(1,key.document);
                try (var rs = ps.executeQuery()) {
                    if (rs.next()) {
                        fingerprint.append("/revision/").append(rs.getLong(1));
                        if (rs.getInt(9)!=key.patient) {
                            counts.merge("unlinked",1,Integer::sum);
                            continue;
                        }
                        if (hash.equals(rs.getString(2))) continue;
                        if (rs.getObject(4)==null || rs.getBoolean(5) || rs.getObject(6)!=null
                                || !"Finished".equals(rs.getString(8))) {
                            counts.merge("protected_sheets",1,Integer::sum);
                            continue;
                        }
                        var old = JSON.readTree(rs.getString(7));
                        var update = new Update(rs.getString(3),rs.getInt(4),
                                !Objects.equals(old.get("details").textValue(),sheet.details()),
                                !Objects.equals(old.get("vitals").textValue(),sheet.vitals()),
                                !Objects.equals(old.get("name").textValue(),sheet.name()));
                        if (update.rename && !Objects.equals(rs.getString(10),old.get("name").textValue())
                                && !Objects.equals(rs.getString(10),sheet.name())) {
                            counts.merge("protected_sheets",1,Integer::sum);
                            continue;
                        }
                        fingerprint.append("/target/").append(update.id).append('/').append(update.version);
                        updates.put(key,update);
                    }
                }
            }
            Update update = updates.get(key);
            if (update != null) {
                if (protectedDetails(c,update)) {
                    updates.remove(key);
                    counts.merge("protected_sheets",1,Integer::sum);
                    fingerprint.append("/protected");
                    continue;
                }
                counts.merge("changed_sheets",1,Integer::sum);
            }
            var result = Projection.project(sheet,key,Projection.id(),(table,cols,values) -> {
                if (update != null && !changedSection(update,table)) return;
                counts.merge(table,1,Integer::sum);
                if ("prescription_items".equals(table) && Projection.PENDING_ROUTE.equals(values[3])) {
                    counts.merge("pending_routes",1,Integer::sum);
                    fingerprint.append("/pending/").append(values[6]);
                }
            });
            if (result.partial()) counts.merge("archive_details",1,Integer::sum);
            if ("Saved".equals(sheet.status())) {
                counts.merge("archived_open_sheets",1,Integer::sum);
                fingerprint.append("/archive");
            }
            pending.add(key);
        }
        progress.accept(new Progress(Stage.SCANNING,keys.size(),keys.size()));
        return new Plan(digest(fingerprint.toString()),keys.size()-pending.size(),pending,updates,counts);
    }

    private static boolean changedSection(Update update,String table) {
        if (table.startsWith("prescription_lists")) return true;
        return table.startsWith("vital_") ? update.vitals : update.medicines;
    }

    // Only replace an untouched projection. Never detach an execution or signature.
    private static final String ITEMS = "SELECT id FROM llp.prescription_items WHERE list_id=?";
    private static final String DAYS = "SELECT id FROM llp.prescription_item_days WHERE item_id IN ("+ITEMS+")";
    private static final String PARTS = "SELECT id FROM llp.prescription_day_parts WHERE day_id IN ("+DAYS+")";
    private static final String VITALS = "SELECT id FROM llp.vital_sign_lists WHERE prescription_list_id=?";
    private static final String VDAYS = "SELECT id FROM llp.vital_sign_days WHERE vital_list_id IN ("+VITALS+")";
    private static final String LOCAL = " AND (version<>0 OR created_by<>0 OR updated_by<>0 OR is_deleted=1)";

    private static boolean protectedDetails(Connection c,Update u) throws SQLException {
        var checks = new ArrayList<String>();
        if (u.medicines) {
            checks.add(ITEMS+LOCAL);
            checks.add(DAYS+LOCAL);
            checks.add(PARTS+LOCAL);
            checks.add("SELECT id FROM llp.prescription_signatures WHERE item_id IN ("+ITEMS+")");
            checks.add("SELECT id FROM llp.prescription_executions WHERE day_part_id IN ("+PARTS+")");
        }
        if (u.vitals) {
            checks.add(VITALS+LOCAL);
            checks.add(VDAYS+LOCAL);
            checks.add("SELECT id FROM llp.vital_sign_entries WHERE day_id IN ("+VDAYS+")"+LOCAL);
        }
        for (String sql : checks) if (scalar(c,sql,u.id)!=null) return true;
        return false;
    }

    private static void replace(Connection c, Key key, Update u, Object[] header, Long actor) throws SQLException {
        execute(c,"UPDATE llp.prescription_lists SET status=?, document_name=CASE WHEN ?=1 THEN ? ELSE document_name END,"
                +" created_at=COALESCE(?,created_at), version=version+1, updated_at=CURRENT_TIMESTAMP, updated_by=?"
                +" WHERE id=? AND patient_id=? AND version=?",
                header[3],u.rename ? 1 : 0,header[2],header.length>4 ? header[4] : null,actor==null ? 0L : actor,u.id,key.patient,u.version);
        if (u.medicines) {
            clear(c,"prescription_day_parts","day_id IN ("+DAYS+")",u.id);
            clear(c,"prescription_item_days","item_id IN ("+ITEMS+")",u.id);
            clear(c,"prescription_items","list_id=?",u.id);
        }
        if (u.vitals) {
            clear(c,"vital_sign_entries","day_id IN ("+VDAYS+")",u.id);
            clear(c,"vital_sign_days","vital_list_id IN ("+VITALS+")",u.id);
            clear(c,"vital_sign_lists","prescription_list_id=?",u.id);
        }
    }

    private static void clear(Connection c,String table,String where,String id) throws SQLException {
        try (var ps = c.prepareStatement("DELETE FROM llp."+table+" WHERE "+where)) {
            ps.setString(1,id);
            ps.executeUpdate();
        }
    }

    // Match the original CLI archive exactly, including LocalDateTime.toString().
    static String archive(LegacySheetReader.Sheet s) {
        var fields = new LinkedHashMap<String,String>();
        fields.put("name",s.name());
        fields.put("author",s.author());
        fields.put("created",s.created()==null ? null : s.created().toString());
        fields.put("approvals",s.approvals());
        fields.put("details",s.details());
        fields.put("vitals",s.vitals());
        fields.put("status",s.status());
        fields.put("editor",s.editor());
        fields.put("edited",s.edited()==null ? null : s.edited().toString());
        return JSON.writeValueAsString(fields);
    }

    private static String digest(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    }
    private static PreparedStatement statement(Connection c,String sql,Object[] args) throws SQLException {
        PreparedStatement ps = c.prepareStatement(sql);
        for (int i=0; i<args.length; i++) ps.setObject(i+1,args[i]);
        return ps;
    }
    private static String scalar(Connection c,String sql,Object... args) throws SQLException {
        try (var ps = statement(c,sql,args); var rs = ps.executeQuery()) {
            return rs.next() ? rs.getString(1) : null;
        }
    }
    private static void execute(Connection c,String sql,Object... args) throws SQLException {
        try (var ps = statement(c,sql,args)) {
            require(ps.executeUpdate() == 1,"unexpected row count");
        }
    }
}
