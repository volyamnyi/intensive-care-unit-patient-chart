package com.superhumans.medicationsheet.legacy;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.*;

import tools.jackson.core.JacksonException;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.*;

/** Read-only legacy snapshot. The caller supplies an authorized, consistent read transaction. */
public final class LegacySheetReader {
    private static final ObjectMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private static final String QUERY = """
            SELECT ml.MedicineListID, ml.PatientRef, ml.DocumentName,
                   ml.MedicineListCreationUser, ml.MedicineListCreationDate,
                   ml.ApprovedRowIndexes, i.MedicineListRef, i.MedicineDetails,
                   i.VitalList, i.Status, i.MedicineListItemEditUser, i.MedicineListItemEditDate
            FROM dbo.MedicineList ml LEFT JOIN dbo.MedicineListItem i ON i.MedicineListRef = ml.MedicineListID
            WHERE ml.PatientRef = ? AND ml.MedicineListID = ?
            """;

    public record Sheet(String name, String author, LocalDateTime created, String approvals,
                        String details, String vitals, String status, String editor, LocalDateTime edited) {
        public boolean busy() { return !"Saved".equals(status) && !"Finished".equals(status); }
        @Override public String toString() { return "Sheet[redacted]"; }
    }
    public static Sheet read(Connection connection, int patient, int document) throws SQLException {
        Map<Integer, Sheet> result = new HashMap<>();
        try (PreparedStatement query = connection.prepareStatement(QUERY)) {
            query.setInt(1, patient); query.setInt(2, document);
            try (ResultSet rs = query.executeQuery()) {
                while (rs.next()) {
                    int id = rs.getInt("MedicineListID");
                    if (rs.wasNull() || rs.getObject("MedicineListRef") == null || result.containsKey(id)
                            || !Objects.equals(rs.getObject("PatientRef", Integer.class), patient))
                        throw new SQLException("Invalid legacy document relationship");
                    Sheet sheet = new Sheet(rs.getString("DocumentName"), rs.getString("MedicineListCreationUser"),
                            rs.getObject("MedicineListCreationDate", LocalDateTime.class),
                            rs.getString("ApprovedRowIndexes"), rs.getString("MedicineDetails"),
                            rs.getString("VitalList"), rs.getString("Status"), rs.getString("MedicineListItemEditUser"),
                            rs.getObject("MedicineListItemEditDate", LocalDateTime.class));
                    validateEnvelope(sheet);
                    result.put(id, sheet);
                }
            }
        }
        if (result.size() != 1 || !result.containsKey(document)) throw new SQLException("Missing sheet");
        return result.get(document);
    }

    static JsonNode parse(String value) throws SQLException {
        if (value == null || value.isBlank()) return JSON.nullNode();
        try { return JSON.readTree(value); }
        catch (JacksonException e) { throw new SQLException("Malformed legacy JSON"); }
    }

    private static void validateEnvelope(Sheet sheet) throws SQLException {
        JsonNode rows = parse(sheet.details);
        JsonNode vitals = parse(sheet.vitals);
        JsonNode approvals = parse(sheet.approvals);
        if (!rows.isArray() || (!vitals.isNull() && !vitals.path("vitalList").isArray())
                || (!approvals.isNull() && !approvals.isArray())
                || sheet.status == null || sheet.status.isBlank())
            throw new SQLException("Invalid legacy envelope");
        for (JsonNode row : rows)
            if (!row.isObject() || !row.path("medicineDetails").isArray())
                throw new SQLException("Invalid legacy row");
        Set<Integer> seen = new HashSet<>();
        for (JsonNode index : approvals) {
            String value = index.asText();
            if (!(index.isIntegralNumber() || index.isTextual()) || !value.matches("0|[1-9][0-9]{0,9}")
                    || Long.parseLong(value) >= rows.size() || !seen.add(Integer.parseInt(value)))
                throw new SQLException("Invalid legacy approval index");
        }
    }
}
