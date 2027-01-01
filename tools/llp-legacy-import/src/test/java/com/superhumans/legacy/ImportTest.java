package com.superhumans.legacy;

import com.superhumans.medicationsheet.legacy.LegacyImport;
import com.superhumans.medicationsheet.legacy.Projection;
import org.junit.jupiter.api.*;
import java.sql.*;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

class ImportTest {
    Connection c;
    Statement s;
    private static final String PART = """
            {"isPlanned":true,"isPlannedAndFinished":false,"isCompleted":true,
             "isCompletedAndFinished":false,"medicineDose":"1","time":"07:30"}
            """;
    private static final String DETAILS = """
            [{"medicineName":"Тест","medicineMethod":"Пероральний","medicineDetails":[
            {"date":"2026-01-01","morning":%1$s,"day":%1$s,"evening":%1$s,"night":%1$s}]}]
            """.formatted(PART);
    private static final String VITAL = """
            {"vitalList":[{"date":"2026-01-01","morning":{"saturation":"98","temperature":"36,6",
            "bloodPressure":"120/80","pain":"0","pulse":"72"},"evening":{}}]}
            """;

    @BeforeEach void setup() throws Exception {
        c = DriverManager.getConnection("jdbc:h2:mem:legacy;MODE=MSSQLServer");
        s = c.createStatement();
        try (var file = getClass().getResourceAsStream("/schema.sql")) {
            s.execute(new String(file.readAllBytes(),StandardCharsets.UTF_8));
        }
        add(1,7,"Saved");
    }
    @AfterEach void close() throws Exception { if (c != null) c.close(); }
    void add(int id,int patient,String status) throws Exception {
        s.execute("INSERT INTO dbo.MedicineList VALUES("+id+","+patient+",'A','test',CURRENT_TIMESTAMP,'[\"0\"]')");
        try(var p = c.prepareStatement("INSERT INTO dbo.MedicineListItem VALUES(?,?,?,?,'test',CURRENT_TIMESTAMP)")) {
            p.setInt(1,id); p.setString(2,DETAILS); p.setString(3,VITAL); p.setString(4,status);
            p.executeUpdate();
        }
    }
    String scalar(String query) throws Exception {
        try(var r = s.executeQuery(query)) { assertTrue(r.next()); return r.getString(1); }
    }
    LegacyImport.Plan run(String scope,String token) throws Exception {
        try { return LegacyImport.run(c,scope,token); }
        finally { c.setAutoCommit(true); }
    }
    @Test void progressExcludesSkippedSheetsAndSeparatesCommit() throws Exception {
        run("all",run("all",null).token());
        add(2,8,"Finished");
        add(3,9,"Saved");
        var events = new java.util.ArrayList<LegacyImport.Progress>();
        var plan = LegacyImport.run(c,"all",run("all",null).token(),null,null,events::add);
        assertEquals(1,plan.skipped());
        assertEquals(new LegacyImport.Progress(LegacyImport.Stage.SCANNING,3,3),events.get(3));
        assertEquals(new LegacyImport.Progress(LegacyImport.Stage.IMPORTING,0,2),events.get(4));
        assertEquals(new LegacyImport.Progress(LegacyImport.Stage.IMPORTING,1,2),events.get(5));
        assertEquals(new LegacyImport.Progress(LegacyImport.Stage.COMMITTING,2,2),events.getLast());
    }
    @Test void roundTrip() throws Exception {
        add(2,8,"Finished");
        var plan = run("patient=7",null);
        assertEquals(4,plan.rows().get("prescription_day_parts"));
        assertEquals("0",scalar("SELECT COUNT(*) FROM llp.prescription_lists"));
        run("patient=7",plan.token());
        assertEquals("Тест",scalar("SELECT medicine_name FROM llp.prescription_items"));
        assertEquals("4",scalar("SELECT COUNT(*) FROM llp.prescription_day_parts WHERE is_completed=1 AND dose='1'"));
        assertEquals("1",scalar("SELECT COUNT(*) FROM llp.vital_sign_entries WHERE spo2=98 AND temperature=36.6 AND systolic_bp=120 AND diastolic_bp=80 AND pain_score=0"));
        assertTrue(scalar("SELECT source_json FROM llp_import.legacy_sheet").contains("07:30"));
        assertEquals(DETAILS,scalar("SELECT MedicineDetails FROM dbo.MedicineListItem WHERE MedicineListRef=1"));
        assertEquals("0",scalar("SELECT COUNT(*) FROM llp.prescription_executions"));
        assertEquals("0",scalar("SELECT COUNT(*) FROM llp.prescription_signatures"));
        var repeat = run("all",null);
        assertEquals(1,repeat.skipped());
        run("all",repeat.token());
        assertEquals("2",scalar("SELECT COUNT(*) FROM llp.prescription_lists"));
        assertEquals(2,run("all",null).skipped());
    }
    @Test void staleAndChangedSource() throws Exception {
        var token = run("sheet=1",null).token();
        s.execute("UPDATE dbo.MedicineListItem SET VitalList=null");
        assertThrows(Projection.Invalid.class,()->run("sheet=1",token));
        assertEquals("0",scalar("SELECT COUNT(*) FROM llp.prescription_lists"));
        run("all",run("all",null).token());
        s.execute("UPDATE dbo.MedicineListItem SET Status='Finished'");
        add(2,7,"Finished");
        add(3,8,"Saved");
        s.execute("UPDATE llp.prescription_lists SET document_name='local'");
        var changed = run("all",null);
        assertEquals(3,changed.pending().size());
        assertEquals(1,changed.rows().get("changed_sheets"));
        run("all",changed.token());
        assertEquals("3",scalar("SELECT COUNT(*) FROM llp.prescription_lists"));
        assertEquals("1",scalar("SELECT COUNT(*) FROM llp.prescription_lists WHERE document_name='local'"));
        assertEquals(3,run("all",null).skipped());
        s.execute("UPDATE dbo.MedicineListItem SET Status='Saved' WHERE MedicineListRef=1");
        var reverted = run("patient=7",null);
        assertEquals(1,reverted.pending().size());
        assertEquals(1,reverted.rows().get("archived_open_sheets"));
        run("patient=7",reverted.token());
        assertEquals("3",scalar("SELECT COUNT(*) FROM llp_import.legacy_sheet WHERE source_id=1"));
        assertEquals(1,run("sheet=1",null).skipped());
    }
    @Test void refreshesSameIdWithoutDuplicatingChildren() throws Exception {
        run("all",run("all",null).token());
        String id = scalar("SELECT id FROM llp.prescription_lists");
        s.execute("UPDATE dbo.MedicineListItem SET MedicineDetails=REPLACE(MedicineDetails,'07:30','08:30'),"
                + " VitalList=REPLACE(VitalList,'120/80','125/80')");
        run("sheet=1",run("sheet=1",null).token());
        assertEquals(id,scalar("SELECT id FROM llp.prescription_lists"));
        assertEquals(java.util.Set.of(java.util.UUID.fromString(id)),LegacyImport.importedIds(c,7));
        assertTrue(LegacyImport.importedIds(c,8).isEmpty());
        assertEquals("0",scalar("SELECT COUNT(*) FROM llp.prescription_lists WHERE status='Saved'"));
        assertEquals("1",scalar("SELECT COUNT(*) FROM llp.prescription_items"));
        assertEquals("4",scalar("SELECT COUNT(*) FROM llp.prescription_day_parts"));
        assertEquals("1",scalar("SELECT COUNT(*) FROM llp.vital_sign_entries WHERE systolic_bp=125"));
        assertEquals("1",scalar("SELECT COUNT(DISTINCT target_id) FROM llp_import.legacy_sheet"));
        assertEquals(1,run("all",null).skipped());
        s.execute("UPDATE llp.prescription_items SET version=1");
        updateDetails(1,DETAILS);
        add(2,8,"Finished");
        var plan=run("all",null);
        assertEquals(1,plan.rows().get("protected_sheets"));
        run("all",plan.token());
        assertEquals("2",scalar("SELECT COUNT(*) FROM llp.prescription_lists"));
    }
    @Test void failedRefreshKeepsThePreviousContentsAndRevision() throws Exception {
        run("all",run("all",null).token());
        String id=scalar("SELECT id FROM llp.prescription_items");
        updateDetails(1,DETAILS.replace("Тест","Changed"));
        var plan=run("all",null);
        s.execute("ALTER TABLE llp.prescription_items ADD CHECK(medicine_name <> 'Changed')");
        assertThrows(SQLException.class,()->run("all",plan.token()));
        assertEquals(id,scalar("SELECT id FROM llp.prescription_items"));
        assertEquals("1",scalar("SELECT COUNT(*) FROM llp_import.legacy_sheet"));
        s.execute("UPDATE dbo.MedicineList SET PatientRef=11");
        assertEquals(1,run("all",null).rows().get("unlinked"));
        assertTrue(run("all",null).pending().isEmpty());
    }
    private String targetStatus(int source) throws Exception {
        return scalar("SELECT p.status FROM llp.prescription_lists p JOIN llp_import.legacy_sheet l "
                + "ON p.id=l.target_id WHERE l.source_id="+source);
    }
    @Test void archivePagingKeepsPatientBoundariesAndOneRowPerTargetAcrossRevisions() throws Exception {
        for (int id=2; id<=31; id++) add(id,7,"Saved");
        add(32,8,"Finished");
        run("all",run("all",null).token());
        s.execute("UPDATE dbo.MedicineList SET DocumentName='changed' WHERE MedicineListID=1");
        run("sheet=1",run("sheet=1",null).token());
        assertEquals("2",scalar("SELECT COUNT(*) FROM llp_import.legacy_sheet WHERE source_id=1"));
        var first = LegacyImport.archivePage(c,7L,0);
        var last = LegacyImport.archivePage(c,7L,1);
        assertEquals(30,first.sheets().size());
        assertTrue(first.hasMore());
        assertEquals(1,last.sheets().size());
        assertFalse(last.hasMore());
        var rows = java.util.stream.Stream.concat(first.sheets().stream(),last.sheets().stream()).toList();
        assertEquals(31,rows.stream().map(LegacyImport.ArchivedSheet::id).distinct().count());
        assertTrue(rows.stream().allMatch(row -> row.patientId()==7 && row.hasVitals()));
        assertEquals("32",scalar("SELECT COUNT(*) FROM llp.prescription_lists WHERE status='Finished'"));
        assertEquals(2,LegacyImport.archivePage(c,null,1).sheets().size());
    }

    @Test void reimportCannotReplaceOrCloseAReopenedSheet() throws Exception {
        run("all",run("all",null).token());
        var archived = LegacyImport.archivePage(c,7L,0).sheets().getFirst();
        assertEquals(0,archived.version());
        s.execute("UPDATE llp.prescription_lists SET status='Saved',version=version+1,updated_by=42");
        s.execute("UPDATE dbo.MedicineList SET DocumentName='changed'");
        assertTrue(LegacyImport.archivePage(c,7L,0).sheets().isEmpty());
        assertTrue(LegacyImport.importedIds(c,7).contains(archived.id()));
        var plan = run("all",null);
        assertEquals(1,plan.rows().get("protected_sheets"));
        assertTrue(plan.pending().isEmpty());
        assertEquals("Saved",targetStatus(1));
        s.execute("UPDATE llp.prescription_lists SET status='Finished',version=version+1");
        assertEquals(2,LegacyImport.archivePage(c,7L,0).sheets().getFirst().version());
    }

    @Test void allImportsAreClosedAndArchiveIsPatientScoped() throws Exception {
        add(2,7,"Saved");
        add(3,7,"Saved");
        add(4,7,"Finished");
        add(5,8,"Saved");
        s.execute("UPDATE dbo.MedicineList SET MedicineListCreationDate=CASE WHEN MedicineListID=3 "
                + "THEN '2023-01-01' ELSE '2024-01-01' END");
        var plan = run("all",null);
        assertEquals(5,plan.pending().size());
        assertEquals(4,plan.rows().get("archived_open_sheets"));
        run("all",plan.token());
        assertEquals("Finished",targetStatus(1));
        assertEquals("Finished",targetStatus(2));
        assertEquals("Finished",targetStatus(3));
        assertEquals("Finished",targetStatus(4));
        assertEquals("Finished",targetStatus(5));
        assertEquals(5,LegacyImport.archivePage(c,null,0).sheets().size());
        var archive = LegacyImport.archivePage(c,7L,0);
        assertEquals(4,archive.sheets().size());
        assertTrue(archive.sheets().stream().allMatch(row -> row.patientId()==7 && row.hasVitals()));
        assertFalse(archive.hasMore());
        assertTrue(LegacyImport.archivePage(c,7L,1).sheets().isEmpty());
        assertEquals("5",scalar("SELECT COUNT(*) FROM llp.prescription_items"));
        assertTrue(scalar("SELECT source_json FROM llp_import.legacy_sheet WHERE source_id=1").contains("\"status\":\"Saved\""));
        assertEquals(5,run("all",null).skipped());
    }
    @Test void unrelatedImportsDoNotInvalidateArchivePreview() throws Exception {
        add(2,7,"Saved");
        add(3,7,"Saved");
        var stale = run("sheet=2",null);
        run("sheet=1",run("sheet=1",null).token());
        assertEquals(stale.token(),run("sheet=2",null).token());
        var sheet = run("sheet=2",null);
        assertEquals(1,sheet.rows().get("archived_open_sheets"));
        run("sheet=2",sheet.token());
        var patient = run("patient=7",null);
        assertEquals(2,patient.skipped());
        assertEquals(1,patient.rows().get("archived_open_sheets"));
        run("patient=7",patient.token());
        assertEquals("Finished",targetStatus(1));
        assertEquals("Finished",targetStatus(2));
        assertEquals("Finished",targetStatus(3));
        assertEquals("3",scalar("SELECT COUNT(*) FROM dbo.MedicineListItem WHERE Status='Saved'"));
    }
    @Test void failedAuditRollsBackImport() throws Exception {
        var token = run("all",null).token();
        var audit = new LegacyImport.Audit() {
            public void updated(int patient,String id) { fail("Unexpected update"); }
            public void previewed(int count) { fail("Unexpected preview"); }
            public void created(int patient,String id) throws SQLException {
                assertEquals("1",scalarCount());
                throw new SQLException("Audit unavailable");
            }
            private String scalarCount() throws SQLException {
                try (var rs = s.executeQuery("SELECT COUNT(*) FROM llp_import.legacy_sheet")) {
                    rs.next();
                    return rs.getString(1);
                }
            }
        };
        var error = assertThrows(SQLException.class, () -> LegacyImport.run(c,"all",token,42L,audit));
        assertEquals("Audit unavailable",error.getMessage());
        assertEquals("0",scalar("SELECT COUNT(*) FROM llp_import.legacy_sheet"));
        assertEquals("0",scalar("SELECT COUNT(*) FROM llp.prescription_lists"));
    }
    @Test void rollbackWholeRun() throws Exception {
        add(2,8,"Finished");
        s.execute("ALTER TABLE llp_import.legacy_sheet ADD CHECK(source_id <> 2)");
        var token = run("all",null).token();
        assertThrows(SQLException.class,()->run("all",token));
        for (String t : new String[]{"llp_import.legacy_sheet","llp.prescription_lists","llp.prescription_day_parts","llp.vital_sign_entries"})
            assertEquals("0",scalar("SELECT COUNT(*) FROM "+t));
    }
    @Test void batchBoundaryAndPreservedChanges() throws Exception {
        String many = "["+String.join(",",java.util.Collections.nCopies(64,DETAILS.strip().substring(1,DETAILS.strip().length()-1)))+"]";
        try (var ps = c.prepareStatement("UPDATE dbo.MedicineListItem SET MedicineDetails=?")) {
            ps.setString(1,many);
            ps.executeUpdate();
        }
        run("all",run("all",null).token());
        assertEquals("256",scalar("SELECT COUNT(*) FROM llp.prescription_day_parts"));
        s.execute("UPDATE llp.prescription_lists SET document_name='updated'");
        run("all",run("all",null).token());
        assertEquals("updated",scalar("SELECT document_name FROM llp.prescription_lists"));
        s.execute("UPDATE llp.prescription_lists SET is_deleted=1");
        assertEquals(1,run("all",null).skipped());
    }
    private void updateDetails(int sheet, String details) throws SQLException {
        try (var ps = c.prepareStatement("UPDATE dbo.MedicineListItem SET MedicineDetails=? WHERE MedicineListRef=?")) {
            ps.setString(1,details);
            ps.setInt(2,sheet);
            ps.executeUpdate();
        }
    }

    @Test void patientPreviewAndApplyNormalizeRoutesWithoutRewritingSource() throws Exception {
        add(2,7,"Finished");
        String[] old = {"  ПЕРОРАЛЬНО ", "В / В", "внутрішньом'ЯЗОВО", "внутрішньовенно", "П/Ш", "Внутрішньомʼязовий"};
        String[] expected = {"Пероральний", "Внутрішньовенний", "Внутрішньом’язовий", "Внутрішньовенний", "Підшкірний", "Внутрішньом’язовий"};
        var rows = new java.util.StringJoiner(",","[","]");
        String row = DETAILS.strip().substring(1,DETAILS.strip().length()-1);
        for (String method : old) rows.add(row.replace("Пероральний",method));
        updateDetails(2,rows.toString());
        assertEquals(1,run("sheet=2",null).pending().size());
        assertEquals(2,run("all",null).pending().size());
        var plan = run("patient=7",null);
        assertEquals(2,plan.pending().size());
        run("patient=7",plan.token());
        for (int i=0;i<expected.length;i++) {
            assertEquals(expected[i],scalar("SELECT medicine_method FROM llp.prescription_items i "
                    + "JOIN llp_import.legacy_sheet m ON m.target_id=i.list_id WHERE source_id=2 AND sort_order="+i));
        }
        assertEquals(rows.toString(),scalar("SELECT MedicineDetails FROM dbo.MedicineListItem WHERE MedicineListRef=2"));
        assertTrue(scalar("SELECT source_json FROM llp_import.legacy_sheet WHERE source_id=2").contains(old[2]));
        assertEquals(2,run("patient=7",null).skipped());
    }

    @Test void unknownOrAbsentMethodKeepsOriginalAndMarksOnlyUnresolvedRows() throws Exception {
        add(2,7,"Finished");
        String row = DETAILS.strip().substring(1,DETAILS.strip().length()-1);
        String original = "["+row+","+row.replace("Пероральний","в/в або в/м")+","+
                row.replace("Пероральний","")+","+row.replace("\"Пероральний\"","null")+"]";
        updateDetails(2,original);
        var preview = run("patient=7",null);
        assertEquals(3,preview.rows().get("pending_routes"));
        assertEquals(2,preview.pending().size());
        run("patient=7",preview.token());
        assertEquals("3",scalar("SELECT COUNT(*) FROM llp.prescription_items WHERE medicine_method=N'Потребує уточнення'"));
        assertEquals("2",scalar("SELECT COUNT(*) FROM llp.prescription_items WHERE medicine_method=N'Пероральний'"));
        assertEquals(original,scalar("SELECT MedicineDetails FROM dbo.MedicineListItem WHERE MedicineListRef=2"));
        assertTrue(scalar("SELECT source_json FROM llp_import.legacy_sheet WHERE source_id=2").contains("в/в або в/м"));
        assertEquals(2,run("patient=7",null).skipped());
    }

    @Test void importsOriginalsAndKeepsRepresentableValues() throws Exception {
        s.execute("UPDATE dbo.MedicineList SET ApprovedRowIndexes='[1]'");
        s.execute("UPDATE dbo.MedicineListItem SET VitalList=REPLACE(REPLACE(REPLACE(VitalList,'98','999'),'120/80','text'),'\"0\"','\"15\"')");
        add(2,7,"Finished");
        updateDetails(2,DETAILS.replace("\"isPlanned\":true","\"isPlanned\":\"unknown\"")
                .replace("\"medicineDose\":\"1\"","\"medicineDose\":2"));
        var plan = run("patient=7",null);
        assertEquals(2,plan.rows().get("archive_details"));
        run("patient=7",plan.token());
        assertEquals("1",scalar("SELECT COUNT(*) FROM llp.vital_sign_entries WHERE spo2=999 AND systolic_bp IS NULL AND pain_score IS NULL AND pulse=72"));
        assertEquals("4",scalar("SELECT COUNT(*) FROM llp.prescription_day_parts WHERE is_planned IS NULL AND dose='2'"));
        assertTrue(scalar("SELECT source_json FROM llp_import.legacy_sheet WHERE source_id=1").contains("text"));
        assertTrue(scalar("SELECT source_json FROM llp_import.legacy_sheet WHERE source_id=2").contains("unknown"));
        assertEquals(2,run("all",null).skipped());
    }
    @Test void malformedContentDoesNotBlockOtherSheets() throws Exception {
        s.execute("UPDATE dbo.MedicineListItem SET Status='editor',VitalList='{',MedicineDetails='raw value'");
        add(2,8,"Saved");
        add(3,9,"Saved");
        updateDetails(3,DETAILS.replace("2026-01-01","bad date"));
        var plan = run("all",null);
        assertEquals(2,plan.rows().get("archived_open_sheets"));
        run("all",plan.token());
        assertEquals("Finished",targetStatus(1));
        assertEquals("Finished",targetStatus(2));
        assertEquals("Finished",targetStatus(3));
        assertEquals("4",scalar("SELECT COUNT(*) FROM llp.prescription_day_parts"));
        assertTrue(scalar("SELECT source_json FROM llp_import.legacy_sheet WHERE source_id=1").contains("raw value"));
        assertTrue(scalar("SELECT source_json FROM llp_import.legacy_sheet WHERE source_id=3").contains("bad date"));
    }

    @Test void ambiguousSourceRelationshipIsNotGuessed() throws Exception {
        s.execute("INSERT INTO dbo.MedicineListItem SELECT * FROM dbo.MedicineListItem");
        add(2,8,"Saved");
        var plan = run("all",null);
        assertEquals(1,plan.rows().get("unlinked"));
        run("all",plan.token());
        assertEquals("Finished",targetStatus(2));
    }
}
