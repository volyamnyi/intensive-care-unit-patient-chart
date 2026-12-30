package com.superhumans.legacy;

import com.superhumans.medicationsheet.legacy.LegacyImport;
import com.superhumans.medicationsheet.legacy.Projection;


import java.sql.*;
import java.time.*;
import java.util.*;
import static com.superhumans.medicationsheet.legacy.Projection.require;

public final class ImportCli {
    public static void main(String[] args) {
        if ((args.length != 2 && args.length != 3)
                || !(args[0].equals("preview") && args.length == 2
                || args[0].equals("apply") && args.length == 3 && args[2].matches("[a-f0-9]{64}"))
                || !args[1].matches("all|(?:patient|sheet)=[1-9][0-9]{0,9}")) {
            System.err.println("preview all|patient=N|sheet=N   OR   apply all|patient=N|sheet=N PREVIEW_TOKEN");
            System.exit(2);
        }
        try {
            String url = System.getenv("LLP_IMPORT_URL");
            require(url != null && url.startsWith("jdbc:sqlserver://"), "LLP_IMPORT_URL");
            Properties props = new Properties();
            props.setProperty("user",Objects.requireNonNull(System.getenv("LLP_IMPORT_USER")));
            props.setProperty("password",Objects.requireNonNull(System.getenv("LLP_IMPORT_PASSWORD")));
            props.setProperty("encrypt","true");
            props.setProperty("trustServerCertificate","false");
            props.setProperty("sendStringParametersAsUnicode","true");
            try (Connection c = DriverManager.getConnection(url,props)) {
                try (Statement settings = c.createStatement()) {
                    settings.execute("SET XACT_ABORT ON; SET LOCK_TIMEOUT 15000; SET ANSI_NULLS ON; SET ANSI_PADDING ON; "
                            + "SET ANSI_WARNINGS ON; SET ARITHABORT ON; SET CONCAT_NULL_YIELDS_NULL ON; "
                            + "SET QUOTED_IDENTIFIER ON; SET NUMERIC_ROUNDABORT OFF;");
                }
                var plan = LegacyImport.run(c,args[1],args.length == 3 ? args[2] : null);
                System.out.printf("%s sheets=%d skipped=%d rows=%s%n",args[0],plan.pending().size(),plan.skipped(),plan.rows());
                if (args.length == 2 && !plan.pending().isEmpty()) System.out.println("token=" + plan.token());
            }
        } catch (Projection.Invalid e) {
            System.err.println("Blocked: " + e.getMessage());
            System.exit(1);
        } catch (Exception e) {
            // SQL errors may include data values. Do not expose them to the console.
            System.err.println("Import failed. Check configuration and repeat preview before retrying."
                    + (e instanceof SQLException sql ? " SQL code=" + sql.getErrorCode() : ""));
            System.exit(1);
        }
    }

}
