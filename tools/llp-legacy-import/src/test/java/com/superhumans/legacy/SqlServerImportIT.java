package com.superhumans.legacy;

import org.junit.jupiter.api.*;
import com.superhumans.medicationsheet.legacy.LegacyImport;
import java.nio.file.*;
import java.security.MessageDigest;
import java.sql.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

// Explicitly invoked by test-mssql.ps1, never uses application connection settings.
class SqlServerImportIT extends ImportTest {
    @Override @BeforeEach void setup() throws Exception {
        int port = Integer.parseInt(System.getenv("LEGACY_LAB_PORT"));
        assertTrue(port > 1024 && port != 11433);
        String expected = System.getenv("LEGACY_LAB_HOST");
        assertTrue(expected.matches("imp[a-f0-9]{10}"));
        String url = "jdbc:sqlserver://127.0.0.1:"+port+";encrypt=true;trustServerCertificate=true;loginTimeout=5";
        c = DriverManager.getConnection(url,"sa",System.getenv("MSSQL_SA_PASSWORD"));
        s = c.createStatement();
        assertEquals(expected,scalar("SELECT LOWER(CONVERT(varchar(128),SERVERPROPERTY('MachineName')))"));
        String db = "ImportTest"+UUID.randomUUID().toString().replace("-","");
        s.execute("CREATE DATABASE "+db);
        c.setCatalog(db);
        assertEquals(db,scalar("SELECT DB_NAME()"));
        Path dir = Path.of(System.getenv("LEGACY_LAB_DDL"));
        var names = List.of("ScriptDigest","TransferDigest","MethodDigest","CategoryDigest");
        var hashes = new HashMap<String,String>();
        int i=0;
        for (String line : Files.readAllLines(dir.resolve("manifest.sha256"))) {
            String[] pair = line.split("\\s+");
            var path = dir.resolve(pair[1]);
            String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
            assertEquals(pair[0],digest);
            hashes.put(names.get(i++),digest);
            String sql = Files.readString(path);
            for (var entry : hashes.entrySet()) sql = sql.replace("$("+entry.getKey()+")",entry.getValue());
            s.execute(sql);
        }
        assertEquals(4,i);
        s.execute(Files.readString(Path.of("install.sql")));
        s.execute(Files.readString(Path.of("route-review.sql")));
        s.execute(Files.readString(Path.of("revisions.sql")));
        s.execute(Files.readString(Path.of("in-place.sql")));
        s.execute("""
                CREATE TABLE dbo.MedicineList(MedicineListID int PRIMARY KEY, PatientRef int,
                    DocumentName nvarchar(255), MedicineListCreationUser nvarchar(255),
                    MedicineListCreationDate datetime2, ApprovedRowIndexes nvarchar(max));
                CREATE TABLE dbo.MedicineListItem(MedicineListRef int, MedicineDetails nvarchar(max),
                    VitalList nvarchar(max), Status nvarchar(255), MedicineListItemEditUser nvarchar(255),
                    MedicineListItemEditDate datetime2);
                """);
        add(1,7,"Saved");
    }

    @Test void resetTargetsOnlyLedgerSheetsAndAllowsFreshImport() throws Exception {
        run("all",run("all",null).token());
        c.setAutoCommit(true);
        s.execute("INSERT INTO llp.prescription_lists(id,patient_id,document_name,status) VALUES (NEWID(),7,'native','Finished')");
        String sql = Files.readString(Path.of("reset-imported.sql"));
        s.execute(sql);
        assertEquals("2",scalar("SELECT COUNT(*) FROM llp.prescription_lists"));
        assertEquals(1,LegacyImport.archivePage(c,null,0).sheets().size());
        String apply = sql.replace("sysname = NULL","sysname = DB_NAME()")
                .replace("bigint = NULL","bigint = 1");
        s.execute(apply);
        assertEquals("native",scalar("SELECT document_name FROM llp.prescription_lists"));
        assertEquals("0",scalar("SELECT COUNT(*) FROM llp.vital_sign_lists"));
        assertEquals("0",scalar("SELECT COUNT(*) FROM llp_import.legacy_sheet"));
        run("all",run("all",null).token());
        assertEquals("2",scalar("SELECT COUNT(*) FROM llp.prescription_lists WHERE status='Finished'"));
    }

    @Test void webImportHistoryAndCliCompatibility() throws Exception {
        add(2, 8, "Finished");
        var plan = run("all",null);
        LegacyImport.run(c,"all",plan.token(),42L);
        c.setAutoCommit(true);
        var history = LegacyImport.history(c);
        assertEquals(1,history.size());
        assertEquals(2,history.getFirst().sheets());
        assertEquals("Supercare #42",history.getFirst().actor());
        assertTrue(history.getFirst().time().endsWith("Z"));
        assertEquals(2,run("all",null).skipped());
        assertTrue(scalar("SELECT source_json FROM llp_import.legacy_sheet WHERE source_id=1").contains("120/80"));
    }

    @Test void databaseProtectsPendingRoutes() throws Exception {
        s.execute("UPDATE dbo.MedicineListItem SET MedicineDetails=REPLACE(MedicineDetails,N'Пероральний',N'???')");
        run("all",run("all",null).token());
        String insert = "INSERT llp.prescription_executions(id,day_part_id) SELECT TOP 1 NEWID(),id FROM llp.prescription_day_parts";
        assertEquals(52104,assertThrows(SQLException.class,()->s.execute(insert)).getErrorCode());
        assertEquals("0",scalar("SELECT COUNT(*) FROM llp.prescription_executions"));
        s.execute("UPDATE llp.prescription_items SET medicine_method=N'Підшкірний'");
        s.execute(insert);
        assertEquals("1",scalar("SELECT COUNT(*) FROM llp.prescription_executions"));
        assertEquals(52030,assertThrows(SQLException.class,()->s.execute(
                "UPDATE llp.prescription_items SET medicine_method=N'Потребує уточнення'")).getErrorCode());
        s.execute("INSERT llp.prescription_lists(id,patient_id) VALUES(NEWID(),88)");
        assertEquals(52030,assertThrows(SQLException.class,()->s.execute(
                "INSERT llp.prescription_items(id,list_id,medicine_name,medicine_method) SELECT NEWID(),id,'Test',N'Потребує уточнення' FROM llp.prescription_lists WHERE patient_id=88")).getErrorCode());
    }
    @Test void limitedImporter() throws Exception {
        s.execute("CREATE USER legacy_reader WITHOUT LOGIN");
        for (String table : List.of("dbo.MedicineList","dbo.MedicineListItem","llp.schema_history"))
            s.execute("GRANT SELECT ON "+table+" TO legacy_reader");
        for (String table : List.of("llp.prescription_lists","llp.prescription_items","llp.prescription_item_days",
                "llp.prescription_day_parts","llp.vital_sign_lists","llp.vital_sign_days","llp.vital_sign_entries",
                "llp_import.legacy_sheet"))
            s.execute("GRANT SELECT, INSERT ON "+table+" TO legacy_reader");
        s.execute("GRANT UPDATE ON llp.prescription_lists TO legacy_reader");
        s.execute("EXECUTE AS USER='legacy_reader'");
        assertEquals("0",scalar("SELECT HAS_PERMS_BY_NAME('dbo.MedicineListItem','OBJECT','UPDATE')"));
        run("all",run("all",null).token());
        assertEquals(1,run("all",null).skipped());
        s.execute("REVERT");
        s.execute(Files.readString(Path.of("revisions.sql")));
        s.execute(Files.readString(Path.of("in-place.sql")));
        s.execute("UPDATE dbo.MedicineList SET DocumentName='changed'");
        s.execute("EXECUTE AS USER='legacy_reader'");
        run("all",run("all",null).token());
        assertEquals("2",scalar("SELECT COUNT(*) FROM llp_import.legacy_sheet"));
        assertEquals("changed",scalar("SELECT document_name FROM llp.prescription_lists"));
        assertEquals("1",scalar("SELECT COUNT(*) FROM llp.prescription_lists"));
    }
}
