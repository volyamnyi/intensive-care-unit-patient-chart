# LLP transfer and verifier

[Issue #566, items 4.1–4.2](https://github.com/volyamnyi/intensive-care-unit-patient-chart/issues/566) · [Lab stand](../../docker/mssql/README.md) · [LLP schema](../../db/mssql/llp/README.md)

An isolated command-line tool. It is not part of the Spring runtime, is not started by the application, and performs no DDL. It copies the 11 medication business tables, `audit_outbox`, and only the `drug_interactions.last_import_at` value from core into `llp.catalog_metadata`. The independent verifier reads both sides and reports discrepancies.

**The tool is lab-only in this revision.** It refuses anything except the isolated `LLPLab` target and the loopback test sources. Corporate use needs the DBA contract from item 1.2, a separately approved connection policy and, if required, a different authentication mechanism.

## Build

```powershell
mvn -B -ntp -f tools/llp-transfer/pom.xml package -DskipTests
```

The shaded JAR is `tools/llp-transfer/target/llp-transfer-1.0.0.jar`. Java 25 is required.

## Environment

Names only; values come from the protected environment and are never printed.

| Variable | Purpose |
|---|---|
| `APP_MIS_DB_URL`, `APP_MIS_DB_USERNAME`, `APP_MIS_DB_PASSWORD` | SQL Server target; must be the exact lab triple |
| `LLP_SOURCE_URL`, `LLP_SOURCE_USERNAME`, `LLP_SOURCE_PASSWORD` | PostgreSQL medication source; database must be `llp_fixture` |
| `LLP_CORE_URL`, `LLP_CORE_USERNAME`, `LLP_CORE_PASSWORD` | PostgreSQL core source; database must be `lab_core` |
| `LLP_EVIDENCE_DIR` | Optional protected directory for mismatch evidence |
| `LLP_TEST_FAIL_AFTER_COMMITS`, `LLP_TEST_FAIL_BEFORE_COMMIT` | Test-only fault injection; honoured only with `-Dllp.transfer.test=true` |

`-Duser.timezone=Europe/Kyiv` is used for the lab process, matching `docker/mssql/test.ps1`.

## Commands

```powershell
java '-Duser.timezone=Europe/Kyiv' -jar tools/llp-transfer/target/llp-transfer-1.0.0.jar status
java '-Duser.timezone=Europe/Kyiv' -jar tools/llp-transfer/target/llp-transfer-1.0.0.jar transfer
java '-Duser.timezone=Europe/Kyiv' -jar tools/llp-transfer/target/llp-transfer-1.0.0.jar verify
```

* `transfer` creates or resumes one run. It refuses a non-empty target without a run, a different manifest, a different source identity, a `FAILED`/`VERIFIED` run, or a row whose source cursor changed.
* `verify` compares both snapshots and writes `VERIFIED` only when every count, key set, value, FK anti-join, outbox state and catalog value matches. A mismatch sets `FAILED`, prints aggregate counters and writes a protected evidence file; the data, values and hashes stay out of stdout.
* `verify` requires `TRANSFERRED` or `VERIFIED` and a complete checkpoint for every manifest table. Premature verification leaves interrupted runs resumable. The report and final status commit together.
* Invalid outbox JSON, invalid stored hash length, inconsistent delivery timestamps or negative attempt counts on either side block `VERIFIED` even if copied exactly. The verifier compares stored hashes; it does not recompute event hashes from serialized payloads.
* `status` prints run state and per-table counters only.

Exit codes: `0` success; `1` controlled configuration/transfer/verification precondition failure; `2` independent verification mismatch.

## Transfer contract

* The source is one `REPEATABLE READ READ ONLY` transaction, opened once per process. A stable fingerprint covers the database identity, PostgreSQL cluster start and `system_identifier`; the medication and core fingerprints are combined in the run.
* The source is read with explicit columns and keyset pagination `WHERE pk > cursor ORDER BY pk`. `audit_outbox` uses `audit_id`; `catalog_metadata` is the single `system_settings` key.
* Each batch is written in one SQL Server transaction together with its checkpoint (`llp_transfer.transfer_checkpoint`). The checkpoint stores table, cursor, last-row digest, seen/inserted counters and completion. A crash before commit loses both; a crash after commit leaves both.
* A second run resumes only after re-reading the cursor row and comparing its digest. Every existing target row with the same PK is compared by typed digest: identical rows are skipped, different rows abort the whole batch. Rows are never updated or overwritten.
* All target values are bound explicitly. UUIDs keep their text form; local timestamps are `datetime2(6)`; instants are `datetimeoffset(6)` UTC; decimals keep scale; JSON is stored as text and checked by the target `ISJSON` constraint. Text length is measured in UTF-16 code units and rejected before the batch when the target column would truncate.
* The target schema is validated against the code manifest before the first write. V003 requires a catalogued Ukrainian administration route on every inserted prescription item. Missing or unrecognized historical methods prevent transfer to v3. The loader does not infer a route or rewrite the source. The application performs no DDL.
* One exclusive `sp_getapplock` loader lock prevents two transfer sessions on the same target.

## Verification contract

The verifier is a separate implementation; it does not use the transfer row digest.

* `COUNT(*)` and distinct key counts on both sides; bidirectional key-set difference.
* Keys sorted outside the database; rows fetched by key chunks and compared field by field. `NULL`, empty string and whitespace are distinct values.
* All eight foreign keys are checked with anti-joins on both sides; the target constraints must be enabled and trusted.
* Historical anomalies are reported, not repaired: active lists per patient, duplicate live periods, missing dictionary ATCs, ATC ordering. Their counts must match the source; non-zero values are for owner review.
* Outbox: state counters, JSON validity, hash length, delivery/lease consistency, negative attempts. The stored `payload_hash` must match on both sides; `backend/.../LabAuditHashTest` additionally proves the existing serializer digest survives the PostgreSQL `jsonb` representation.
* `catalog_import_time` compares only the transferred core key.

## Lab tests

```powershell
pwsh -NoProfile -File docker/mssql/test.ps1 -Transfer
pwsh -NoProfile -File docker/mssql/test.ps1 -Scale
```

The test class seeds the disposable `llp_fixture` and `lab_core`, cleans `LLPLab` before and after each case, and covers: full cycle and repeat, crash after commit and before commit, cursor change, source identity change, target conflict ahead of the cursor, pre-existing target rows, UTF-16 overflow, empty table, field tamper, JSON key reorder, valid-FK change and missing row. `-Scale` adds a synthetic A-profile run (about 407 lists, 633 items, 13k days, 53k parts, 5.6k outbox rows). The lab measured **72,968 rows / 13 tables: transfer ~7.3 s, verify ~2.9 s**; no external sort was needed at this size. Both are gated by `-Dllp.lab=true` and never run in CI without the lab.

## Limits and next steps

* Not yet exercised: UI/E2E, all 32 HTTP operations, handover, load/soak, deadlocks and a DBA-configured target. These belong to phase 6 and later.
* PK sets are held in memory for the independent comparison. The A-profile rehearsal (72,968 rows) passed within the lab memory budget; a larger production slice still needs an external sort or a DBA-approved comparison strategy.
* The tool has no DDL rights and no relay. It does not stop a running relay; the operator must freeze writers and the relay, then confirm the outbox state counters.
* The final cutover and removal of the PG/Liquibase medication path are not part of this tool. Do not delete the old database or run this against a corporate endpoint without the approved runbook.
