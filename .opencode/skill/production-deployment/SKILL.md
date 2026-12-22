---
name: production-deployment
description: Production operations, deployment and database-migration skill for the live Supercare system at supercare.superhumans.com. Use whenever the user mentions deploying or releasing to production (продакшн, деплой, реліз), rebuilding or restarting the live backend/frontend, adding or changing a Liquibase changeset or migration for core/icu/prosth (міграція), SQL Server / MSSQL medication-sheet schema or DBA package DoctorEleks.sql (ЛЛП, APP_MIS_DB_*, llp.schema_history), changing the DB schema of a live system, pg_dump backups or pg_restore for the three PostgreSQL DBs (бекап, відновлення), point-in-time recovery, rolling back a failed release, DATABASECHANGELOG checksums or lock, seed data or demo users in prod, or safe SQL (idempotent changesets, CONCURRENTLY indexes, forward-fix vs rollback). Use it even when the user does not say "production" but is touching schema or migrations that will reach a live system. Detail lives in docs/Production-Deployment-Runbook.md, docs/LLP-DBA.md, db/mssql/llp/DoctorEleks.md and docker/mssql/README.md.
---

# Production Deployment Skill

Governs **operating** the Supercare system in production and evolving its schema after
go-live. AGENTS.md continues to govern repository and development work; use this skill
with the runbook for production operations. Higher-level instructions always take
precedence.

## Project status (read first)

### SQL Server medication sheet (ЛЛП) — choose by installed version

The current JAR expects **v4**. Check the release's
`MedicationSqlServerConnection.EXPECTED_SCHEMA_VERSION` and its lab twin before deployment.
The DBA confirms the installed state in the intended database. Compare every ordered
`llp.schema_history(schema_version, script_digest)` row with the corresponding entry in
`db/mssql/llp/manifest.sha256`. Startup checks the maximum version
and JDBC session options. It does not validate migration digests.

| Confirmed state | DBA action for this release |
|---|---|
| Both LLP schemas absent | Choose one fresh install from the profiles below. |
| Verified v2 | Run `DoctorEleks-upgrade-v3.sql`, verify versions 1–3, then follow the v3 row. |
| Verified v3 | Run `DoctorEleks-upgrade-v4.sql` and verify versions 1–4. |
| Verified v4 | No installation or upgrade. Verify readiness and investigate any drift. |
| Partial installation, unknown version, gaps or digest mismatch | Stop and reconcile with the DBA before selecting a package. |

Fresh installs only, per `db/mssql/llp/DoctorEleks.md`:
- SQL Server 2022 / level 110 / `Latin1_General_CI_AI` / RCSI ON uses `DoctorEleks-110.sql`.
- Level ≥160 / CI_AS / RCSI OFF uses `DoctorEleks.sql`.
- If neither profile matches, stop. Never change MIS database settings to pass a guard.

Run `node db/mssql/llp/build-doctoreleks.cjs --check` offline. It checks V001–V004 against
the manifest and verifies all four generated packages. Record each selected package's
SHA-256 in the change ticket and compare it with the file on the DBA workstation.
The manifest contains migration hashes only. Quiesce LLP writes before an upgrade.
For each step, the DBA rehearses and applies the entire batch as described below,
then verifies history in a fresh session before proceeding. Start the compatible JAR
after the final verification. Never execute individual V00N scripts in production.

### Comparing an existing server with Docker

Use `db/mssql/llp/compare_local_with_server_mssql_schemas/` when available.
Treat `schema_comparison.md` and saved exports as dated evidence. For a new comparison,
pair CSV rows by schema and table. Ignore generated DF__/PK__ suffixes only after
checking the corresponding definitions. Never recreate objects from the CSV.

Ask the DBA for read-only `parity_details.sql` output and compare with a current
`LLPLab` baseline (example in `docker_parity_details.txt`). Verify 14 + 3 tables,
history digests, enabled and trusted FK/CHECK constraints, FK actions, enabled indexes,
included columns and filters. Confirm the unique item/date index on
`llp.prescription_item_days` filters on `is_deleted = 0`, the enabled
`llp.require_medicine_method` trigger agrees with V003, and
`llp.prescription_items.medicine_category_name` is nullable `nvarchar(255)` per V004.
Review trigger text if hashes differ. Treat hidden metadata as unverified.
Check explicit binary collations against the migrations. Compare inherited collations,
compatibility level and RCSI with the approved server profile. The 110 profile
intentionally differs from Docker. Escalate unexplained differences to the DBA.

### Live environment

- **Production is live.** The system has been running at `supercare.superhumans.com`
  since 2026-10-07 and is actively deployed (last verified deploy 2026-11-26 from commit
  `aabcf58e`). This skill governs that live system, not a hypothetical first deploy.
- **Live layout (verified on the production host):**
  - Backend: systemd unit `ictc.service` (`User=ictc`,
    `EnvironmentFile=/etc/environment-file-ictc`, plain HTTP on `127.0.0.1:8085`,
    `--server.ssl.enabled=false`), JAR via symlink `/opt/ictc/app.jar` →
    `/opt/ictc/releases/app-1.0.0-<YYYYMMDD-HHMM>-<sha>.jar`.
  - Frontend: static build in `/var/www/ictc` (owner `www-data`), served by nginx site
    `/etc/nginx/sites-enabled/supercare`; nginx terminates TLS (Let's Encrypt) and
    proxies `/api/` to `127.0.0.1:8085`. `/actuator/*` is not proxied, and the local
    actuator endpoint is auth-protected (401) — smoke via HTTPS pages/API instead.
  - Databases: PostgreSQL for `my_fullstack_core`, `my_fullstack_icu`, `my_fullstack_prosth`
    (3 DBs, Liquibase) and **SQL Server for the medication sheet** (`DoctorEleks`, schemas
    `llp` + `llp_transfer`, schema version 4). The application code is SQL Server-only for
    ЛЛП — there is no `app.datasource.med` PostgreSQL config and no `medLiquibase`; it reads
    only `APP_MIS_DB_URL`, `APP_MIS_DB_USERNAME`, `APP_MIS_DB_PASSWORD`. The SQL Server DDL
    is applied **only by the DBA** via the selected packages in `db/mssql/llp/`
    (SHA-256 checked; default rehearsal `DECLARE @Apply bit = 0;`, install `@Apply = 1`), never
    by the application. Locally ЛЛП uses Docker `LLPLab` (`docker/mssql/start-local.ps1`);
    production uses the saved real-MIS `APP_MIS_DB_*` values in `/etc/environment-file-ictc`.
    Deploying an app release that requires a newer `llp` schema version than production has
    is blocked until the DBA applies the matching package; the app validates
    `MAX(schema_version)` from `llp.schema_history` at startup. If the production host still
    runs the previous PostgreSQL-medication release, treat the switch as a coordinated
    migration release: DBA applies the package, the operator adds the saved `APP_MIS_DB_*`
    values to `EnvironmentFile`, then the new JAR starts; after cutover never roll back to a
    JAR that expects PostgreSQL `app.datasource.med` without explicit DBA/owner approval.
  - Backups/releases: pre-deploy `pg_dump -Fc` sets + `DATABASECHANGELOG` snapshots for the
    **three PostgreSQL DBs** in `/opt/ictc/backups/*-preDeploy-<YYYYMMDD-HHMM>.*` (owner
    `postgres`); frontend release archives are also kept in `/opt/ictc/releases/`. SQL Server
    `DoctorEleks` backups/PITR are DBA-owned and must be coordinated through the DBA/change
    process — do not `pg_dump` `my_fullstack_med`, and do not take SQL Server backups with the
    app's `APP_MIS_DB_*` account.
- **Verified operational gaps (do not overstate):** no scheduled backup job, WAL
  archiving/PITR, pgBackRest stanza, deploy pipeline or staging environment is
  configured; backups exist only for pre-deploy snapshots; no restore-drill record was
  found. Backups, retention tiers and WAL settings remain recommendations to set up and
  verify. Never claim "daily dumps run at 02:00" or similar present-tense claims.
- **Deployment is manual:** build → pre-deploy dumps → JAR/frontend swap → restart →
  smoke. The verified routine is in "Before deploying to production" below. Docker
  Compose remains an optional template only (runbook A.2/A.3); Kubernetes is out of
  scope.
- CI (`.github/workflows/playwright.yml`) **does not deploy**. It is test-only.

## Agent guardrails

- **Explicit instruction required.** In this environment the agent does have shell and
  passwordless sudo on the production host, and may build, deploy and restart the live
  stack — but only when the user explicitly asks for that operation. Follow the verified
  routine below; do not deploy or restart speculatively.
- Before any destructive step (`pg_restore`, `DROP DATABASE`, `DROP`, `DELETE`,
  `TRUNCATE`, lock release), state exactly which data it affects and ask the human to
  confirm. Approver roles are not defined in the project; do not invent them. Ask who
  has authority.
- **Secrets:** refer to env variable *names* or `${...}` references only. Never read,
  print or paste values (passwords, JWT secret, MIS/LDAP credentials) into chat, code,
  logs, tests, fixtures, screenshots, Issues or PRs. Patient data and database dumps get
  the same protection: do not expose record contents in agent output or artifacts; use
  counts, status codes or appropriately anonymized evidence where possible.
- The agent may run read-only production diagnostics (`systemctl status`, `journalctl`,
  `curl` smoke checks, `ps`) and `pg_dump` for the required pre-deploy backups of the three
  PostgreSQL DBs, and may run `psql`/`mvn` against **local dev/test databases** to verify a
  changeset. Do not modify production data (clinical records, users, RBAC,
  `DATABASECHANGELOG`, SQL Server `llp`/`llp_transfer`/`llp.schema_history`) outside an
  approved deploy/migration. Never use the production `APP_MIS_DB_*` credentials from the
  agent session to connect to the real MIS `DoctorEleks` — code/DB checks use the local Docker
  `LLPLab` or the strict `llp-mssql-lab` profile; SQL Server DDL/DML on production `DoctorEleks`
  is executed only by the DBA under a change ticket, never by the agent.

## Non-negotiables

1. **Schema-change paths are split by module — no exceptions.**
   - **PostgreSQL `core` / `icu` / `prosth`** (`my_fullstack_core`, `my_fullstack_icu`,
     `my_fullstack_prosth`): Liquibase is the ONLY legal schema-change path. Each has its own
     `SpringLiquibase` bean and master yaml (`db/changelog/db.changelog-master-<mod>.yaml`);
     `ddl-auto` is `none` (`MultiDatabaseSupport`). No manual `psql` DDL in production, ever.
     `spring.liquibase.enabled` and `spring.sql.init` stay disabled.
   - **Medication sheet (ЛЛП) in SQL Server `DoctorEleks`** (schemas `llp` + `llp_transfer`):
     there is **no Liquibase** (`medLiquibase` bean is gone and `data-med.sql` is not
     executed), and PostgreSQL `app.datasource.med` config does not exist. DDL changes go
     only into versioned migrations in `db/mssql/llp/`. The named DBA runs each
     selected SHA-256-verified package under a change ticket. Rehearse with
     `DECLARE @Apply bit = 0;` (expect `LLP REHEARSAL ROLLED BACK`), then install with
     `DECLARE @Apply bit = 1;` (expect `LLP COMMITTED`). Fresh installs refuse existing
     schemas (`53004`) or incompatible database settings (`53005`). The package must never manage logins/users/roles/
     grants (`CREATE/ALTER/DROP LOGIN|USER|ROLE`, `GRANT/DENY/REVOKE`, `EXECUTE AS` are
     forbidden — the build script rejects them); it uses the existing technical account via
     `APP_MIS_DB_*`. Touch only `llp` and `llp_transfer`; never `dbo` or any MIS object. No
     ad-hoc SSMS/T-SQL DDL/DML against `DoctorEleks` in production.
2. **Never edit an applied changeset or an applied SQL Server package.** For PostgreSQL the
   checksum in `DATABASECHANGELOG` makes startup fail with `ChecksumMismatchException`; fix
   forward with a NEW file + NEW changeset id + one `include` line. Canonical example:
   `core/005-role-permissions-add-prescription-list-create.sql`. For SQL Server never edit
   an applied `V00N__*.sql`, its manifest digest, the template in a way that changes an already
   released package, or a released install or upgrade script; add a new `V00N` + updated manifest and
   rebuild. Bump the app's expected schema version and ship the compatible JAR in the same
   release before the DBA applies a newer package.
3. **Never hand-edit or delete rows of `DATABASECHANGELOG` or `llp.schema_history` (and
   never modify/drop anything in `llp_transfer` manually).** The application validates
   `MAX(schema_version)` in `llp.schema_history` at startup (currently expects version 4);
   `llp_transfer` is written only by the standalone transfer tool, not by runtime code.
4. **MIS is absolutely read-only** (never implement MIS write methods; a tripwire test
   enforces it) and **AD/LDAP is read/verify-only** (bind/search/read, no writes).
   `DoctorEleks` is the real MIS database: the medication-sheet runtime uses only the `llp`
   schemas through its existing technical account, and the agent must never connect local,
   test or migration code to the real MIS DB using saved production credentials.
5. **Production env flags** (names only; values come from `EnvironmentFile`/vault):
   - `APP_SEED_DATA_ENABLED=false`. The `prod` profile also sets it, and `SeedDataGuard`
     aborts startup if `prod` is active with seeding on. Still verify it explicitly. When
     seeding is enabled, `SeedDataInitializer` loads SQL fixtures for core/icu/prosth and
     calls `UserSeedService`; it never seeds the medication sheet (`medLiquibase` and
     `data-med.sql` are not executed). User accounts are created only when matching
     `APP_TEST_USERNAME*`/`APP_TEST_PASSWORD*` values are configured. No public default
     user passwords are embedded in production SQL. Keep test-seeding variables out of
     production. If seeding ran, have the operator review and remove inappropriate fixture
     data and any environment-seeded test accounts; never assume their credentials.
   - `APP_JWT_SECRET`: a fresh value (`openssl rand -base64 64`). `JwtSecretGuard` aborts
     startup in `prod` if the dev default is present.
   - `APP_DATASOURCE_{CORE,ICU,PROSTH}_{URL,USERNAME,PASSWORD}`, non-superuser app role.
     There is no `APP_DATASOURCE_MED_*` anymore.
   - `APP_MIS_DB_URL`, `APP_MIS_DB_USERNAME`, `APP_MIS_DB_PASSWORD` — the only values read
     for the medication-sheet SQL Server JDBC connection. Production uses the saved
     real-MIS values; the URL must be `jdbc:sqlserver://…;databaseName=DoctorEleks;…` with
     `encrypt=true` (optional `trustServerCertificate=true|false`), no embedded credentials,
     no duplicate/unknown properties. Local dev uses the Docker `LLPLab` values from
     `docker/mssql/.env` via `docker/mssql/start-local.ps1`. Never print these values.
   - `APP_MIS_API_BASE_URL/LOGIN/PASSWORD/INSTALLATION_GUID` (+ optional
     `APP_MIS_API_TOKEN_PATH/RUN_PATH`). No mock mode; missing keys fail startup.
   - `APP_CORS_ALLOWED_ORIGINS` (exact allowlist), `SPRING_PROFILES_ACTIVE=prod`
     (Swagger off), `LOGGING_LEVEL_ROOT=INFO`, `LOGGING_LEVEL_COM_SUPERHUMANS=INFO`.
6. **Before ANY deploy:** `pg_dump -Fc` all **three** PostgreSQL DBs (`core`, `icu`,
   `prosth`) and snapshot their `DATABASECHANGELOG`. For SQL Server `DoctorEleks`, confirm
   with the DBA that a backup/PITR point exists and that the `llp` schema version matches the
   release (`llp.schema_history`); do not `pg_dump my_fullstack_med` and do not use
   `APP_MIS_DB_*` to dump the MIS database.
7. **For an upgrade, rollback may require the previous JAR and a database restore, only
   when forward-fix is not viable** (see "Restore vs forward-fix"). Never
   `liquibase:rollback` in production. Production is live and prior release JARs are kept
   in `/opt/ictc/releases/`; a code-only rollback via the symlink is allowed only when the
   old JAR is compatible with the current schemas of the three PostgreSQL DBs **and** the
   installed SQL Server `llp` schema version (a pre-cutover JAR that still expected PostgreSQL
   `app.datasource.med` is not a compatible rollback target unless the DBA and operator
   explicitly restore the old layout). SQL Server schema rollback/recovery is DBA-owned and
   needs explicit sign-off; never drop or rewrite `llp`/`llp_transfer` ad hoc.
8. Use Conventional Commits if a commit is explicitly requested; SQL files must be UTF-8
   without BOM; module boundaries (ArchUnit, oxlint) apply to code accompanying a migration.

## When a schema change is requested

1. Identify the storage first:
   - `core` / `icu` / `prosth` → PostgreSQL Liquibase: DB, master yaml, author
     (`split-core`, `split-icu`, `split-prosth`).
   - medication sheet (ЛЛП / `medication-sheet`) → **SQL Server DBA package**, never
     Liquibase and never `app.datasource.med` PostgreSQL. Follow the SQL Server package
     procedure at the end of this section.
2. For PostgreSQL, find the highest number:
   `grep -rhE '^--changeset' backend/common/src/main/resources/db/changelog/<mod>/`
   Convention: new id = max+1 within that module (Liquibase identity is id + author +
   file, so this is project policy, not a Liquibase rule). Some historical files reuse
   numbers across filenames; do not renumber or edit them. For every new changeset,
   allocate a new module-wide number, including for a "revert" changeset.
3. Create `db/changelog/<mod>/NNN-<short-name>.sql` (PostgreSQL modules only):

   ```sql
   --liquibase formatted sql

   -- Replace NN with the next module ID before use; this is a template, not a literal ID.
   --changeset split-icu:NN
   --comment Short human description of the change
   ALTER TABLE episodes ADD COLUMN assigned_to_login VARCHAR(64);
   --rollback ALTER TABLE episodes DROP COLUMN assigned_to_login;
   ```

   `--rollback` blocks are for dev use and documentation only; they never run in prod.
4. Append exactly one `include` to `db.changelog-master-<mod>.yaml`. Every `.sql` file in
   the module folder must be included exactly once (a missed include fails silently).
5. **SQL rules:**
   - Prefer safe retry behavior where appropriate, but do not add `IF NOT EXISTS` / `IF
     EXISTS` blindly: these can hide schema drift (for example, an existing column with the
     wrong type). Inspect the existing definition or use an explicit Liquibase precondition.
     For static definition inserts, use `ON CONFLICT DO NOTHING` rather than `DO UPDATE`,
     which can overwrite operator-edited values.
   - **One logical step per changeset.** `ADD COLUMN`, backfill `UPDATE` and `SET NOT NULL`
     are separate changesets; do not copy runbook examples that bundle steps.
   - Every `UPDATE`/`DELETE` has a `WHERE`.
   - No `DROP COLUMN`/`DROP TABLE` in the release where code still reads it. Release N
     stops using it, release N+1 drops it, with at least a week of observation between.
   - Rename or type change: new column → backfill → switch code → drop old (next release).
   - New RBAC permission: `INSERT INTO permissions ... ON CONFLICT (code) DO NOTHING`.
     Definitions are SQL-seeded; grants come from `PermissionService.seedIfEmpty` or a
     separate changeset. Pre-inserting grants in SQL suppresses the default-matrix seed on
     fresh installs, so follow `core/005`.
   - Never write a changeset/package that deletes or archives data younger than its
     retention: `audit_logs` 2 years (ТЗ §81), `hourly_records` 5 years, and
     `prescription_executions` (SQL Server, changes only through the DBA package) 5 years.
     Confirm with the owner whether these are binding or proposed.
6. **SQL Server medication-sheet changes (DBA package only).** Do not create a Liquibase
   changeset for ЛЛП and do not add `app.datasource.med`. The only path is a new versioned
   file `db/mssql/llp/V00N__<short-name>.sql` (UTF-8, LF) registered in the package build:
   - Follow `db/mssql/llp/README.md` and `docs/LLP-DBA.md`. Register the new
     migration digest in `manifest.sha256` without changing earlier entries. Extend
     the builder and verification for both fresh installs and the forward upgrade.
     Regenerate with `node db/mssql/llp/build-doctoreleks.cjs` and rerun with `--check`.
   - The build script must keep rejecting login/user/role/grant/`EXECUTE AS` statements and
     the package must touch only `llp` and `llp_transfer` — never `dbo`, MIS tables, logins,
     users/roles or permissions (`public` included). The runtime uses the existing technical
     account from `APP_MIS_DB_*`.
   - Test on the synthetic Docker lab before shipping: default rehearsal (`@Apply = 0`) must
     print `LLP REHEARSAL ROLLED BACK` and leave `dbo` untouched; install (`@Apply = 1`)
     must print `LLP COMMITTED`; repeat apply must be refused; verify the 14 `llp` + 3
     `llp_transfer` tables and `schema_history`. Never run against real MIS `DoctorEleks`
     from this repository or with saved production credentials — the DBA applies the
     SHA-256-matching file under a change ticket.
   - If the package bumps the schema version, update the app's expected schema version
     (`MedicationSqlServerConnection.EXPECTED_SCHEMA_VERSION`, and the lab twin
     `MedicationSqlServerLab.EXPECTED_SCHEMA_VERSION`) and ship the compatible JAR; the app
     fails startup if `MAX(schema_version)` differs from the expected version. Coordinate
     order with the DBA: never apply a newer schema than the running app understands.
7. **Large-table precautions** (PostgreSQL Liquibase modules only — apply to
   `hourly_records`, `audit_logs`, `generated_pdfs`, prosthetics `evidence_files`, or any
   table whose size is unknown; check current production sizes before assuming they are
   small):
   - `CREATE INDEX CONCURRENTLY` must use a changeset header with
     `runInTransaction:false`. Do not put transaction-dependent statements in that
     changeset. A failed build can leave an `INVALID` index; `CREATE INDEX CONCURRENTLY IF
     NOT EXISTS` can silently skip it. Prefer an explicitly reviewed restart-safe rebuild
     changeset (`DROP INDEX CONCURRENTLY IF EXISTS <name>` followed by `CREATE INDEX
     CONCURRENTLY <name> ...`) when the target index is expected to be absent or is
     intentionally being rebuilt. Check the index definition/state first; do not blindly
     drop an existing valid index. Test failure and retry behavior on a scratch database.
   - For transactional DDL changesets, use transaction-local limits such as
     `SET LOCAL lock_timeout = '5s'` and a suitable `SET LOCAL statement_timeout` at the
     start of the changeset. For `runInTransaction:false` changesets, do not add session
     `SET` commands that could leak settings through a pooled connection; configure and
     verify timeout handling separately, and ensure any session settings are reset on both
     success and failure.
   - `SET NOT NULL`: `CHECK (col IS NOT NULL) NOT VALID` → `VALIDATE CONSTRAINT` (own
     changeset) → `SET NOT NULL`.
8. **Verify locally (no staging exists):** `mvn clean package` (never trust a stale fat
   JAR), `npm run lint`, `npx tsc --noEmit`, run the relevant tests locally, and start the
   app against a scratch/local DB to see the new changeset `ran successfully`. Because
   production data exists, also apply it to a scratch DB restored from the latest pre-deploy
   dump before shipping. For medication-sheet SQL Server changes additionally run the Docker
   lab checks (`pwsh -NoProfile -File docker/mssql/test.ps1`, `node docker/mssql/lab.cjs verify`,
   and the local start `docker/mssql/start-local.ps1` against Docker `LLPLab`, never against
   real MIS). For the strict lab profile keep `llp-mssql-lab` checks intact (LLPLab, `llp_test`,
   `synthetic-v1`, local MIS stub) — do not weaken them to make local start work.
9. Use Conventional Commits if a commit is explicitly requested; do not stage or commit
   without that request. **CI runs only if the user explicitly asks**: do not push just to
   trigger it and do not poll `gh run watch` unprompted (AGENTS.md).

## Before deploying to production

- [ ] Local verification above is green; build was `clean package`.
- [ ] **SQL Server medication sheet readiness (DBA-owned)** — follow the package
      selection above. Confirm 14 `llp` and 3 `llp_transfer` tables, versions 1–4 with
      matching migration digests, and compatibility with the release JAR. Resolve
      any reported schema drift with the DBA. A matching CSV alone cannot prove parity.
      Production `EnvironmentFile` contains `APP_MIS_DB_URL`, `APP_MIS_DB_USERNAME`,
      `APP_MIS_DB_PASSWORD` (names only; never read/print values) pointing at real MIS
      `DoctorEleks`; no `APP_DATASOURCE_MED_*`, no `medLiquibase` startup entry. If the new
      release changes the expected schema version, the DBA applies the matching package in
      the agreed order so the running app never sees an unexpected version.
- [ ] For an upgrade (the normal case): previous release JARs are on disk
      (`/opt/ictc/releases/`); note the current symlink target so a code rollback is
      possible if the new release applies no schema changes. Confirm the previous JAR is
      compatible with the SQL Server `llp` schema (a pre-cutover PostgreSQL-med JAR is not
      compatible unless the old layout is explicitly restored with DBA approval).
- [ ] App stopped/drained so no writes occur while the three PostgreSQL database dumps and
      changelog snapshots are taken. Stop-the-app is the normal path; rolling deploy only for
      backwards-compatible changes. Prefer low-traffic hours; no maintenance window is
      defined yet.
- [ ] `pg_dump -Fc --no-owner --no-privileges` for the 3 PostgreSQL DBs (`core`, `icu`,
      `prosth`) using one recorded backup set/timestamp. SQL Server `DoctorEleks` backup is
      coordinated with the DBA through the change process; do not `pg_dump my_fullstack_med`.
- [ ] `pg_restore --list <dump> > /dev/null` for each PostgreSQL dump. This checks the archive
      listing, not recoverability; recoverability requires a successful scratch restore drill.
- [ ] `DATABASECHANGELOG` snapshot per PostgreSQL DB (`SELECT id, author, filename,
      dateexecuted ...`) saved with the same backup set.
- [ ] Dumps are encrypted, stored off-host, access-restricted (patient data).
- [ ] Env checklist (names only; never print values from
      `/etc/environment-file-ictc`): `APP_SEED_DATA_ENABLED=false`, non-dev
      `APP_JWT_SECRET`, MIS API vars set, `APP_MIS_DB_*` set for SQL Server ЛЛП, and no
      `APP_TEST_USERNAME*`/`APP_TEST_PASSWORD*` test-user seed credentials.
- [ ] A restore drill on a scratch DB (runbook 3.7) has been done at least once and its
      duration recorded; SQL Server restore/PITR drills are tracked by the DBA.

### Verified routine (2026-11-26; database steps updated 2026-12-16 for SQL Server ЛЛП)

Manual deploy of the current `HEAD` (adjust `<TS>` = `YYYYMMDD-HHMM`, `<sha>` =
`git rev-parse --short HEAD`; run PostgreSQL DB steps as `postgres`):

```bash
# 0. Pre-checks (no secret values in output)
# - Confirm with the DBA/operator that DoctorEleks is backed up, any required
#   install or upgrades are verified, and llp.schema_history matches this
#   JAR's expected version (currently 4). Never read/cat /etc/environment-file-ictc and
#   never print APP_MIS_DB_* values.
# - Confirm with the operator that APP_MIS_DB_URL/USERNAME/PASSWORD are configured and
#   APP_DATASOURCE_MED_* is absent.

# 1. Builds (run before stopping the service)
(cd backend && mvn clean package -DskipTests)
(cd frontend && npm run build)

# 2. Freeze writes, then take the pre-deploy backup set for the three PostgreSQL DBs
systemctl stop ictc
for db in core icu prosth; do
  sudo -u postgres pg_dump -Fc --no-owner --no-privileges \
    -d "my_fullstack_$db" -f "/opt/ictc/backups/my_fullstack_${db}-preDeploy-<TS>.dump"
  sudo -u postgres psql -d "my_fullstack_$db" -Atc \
    "SELECT id,author,filename,dateexecuted FROM databasechangelog ORDER BY dateexecuted" \
    | sudo -u postgres tee "/opt/ictc/backups/databasechangelog-my_fullstack_${db}-preDeploy-<TS>.txt" >/dev/null
  sudo -u postgres pg_restore --list "/opt/ictc/backups/my_fullstack_${db}-preDeploy-<TS>.dump" >/dev/null
done

# 3. Install the release (JAR + frontend) and switch the symlink
sudo install -o ictc -g ictc -m 0644 backend/app/target/app-1.0.0.jar \
  "/opt/ictc/releases/app-1.0.0-<TS>-<sha>.jar"
sudo ln -sfn "/opt/ictc/releases/app-1.0.0-<TS>-<sha>.jar" /opt/ictc/app.jar
sudo tar -C frontend/dist -czf "/opt/ictc/releases/frontend-<TS>-<sha>.tar.gz" .
sudo chown ictc:ictc "/opt/ictc/releases/frontend-<TS>-<sha>.tar.gz"
sudo rsync -a --delete --chown=www-data:www-data frontend/dist/ /var/www/ictc/

# 4. Start backend, reload nginx, wait for startup
sudo systemctl start ictc
sudo nginx -t && sudo systemctl reload nginx
sudo journalctl -u ictc --since "-3 min" -o cat | grep -E "Started IcuPatientChartApplication|LLP medication datasource|ERROR|Checksum"
```

Backend startup normally takes ~15 s. The `rsync --delete` intentionally removes stale
hashed bundles from the web root. If startup reports `Missing APP_MIS_DB_URL`,
`Invalid APP_MIS_DB_URL`, or `LLP SQL Server unavailable or incompatible schema`, stop and
fix the env with the operator / DBA — do not bypass the check.

## After starting the new JAR

- Confirm the running process uses the new release: `systemctl show -p MainPID --value
  ictc` and `ps -o args= -p <pid>` show `-jar /opt/ictc/app.jar`, and the symlink resolves
  to the release JAR you just installed.
- Log: each new PostgreSQL changeset `ran successfully` (or `previously ran`), then
  `Started IcuPatientChartApplication`, and the medication line
  `LLP medication datasource: SQL Server (profiles: prod)` with Hikari pool `llp`
  (and `SQLServerDialect` if dialect logging is visible). Check the three Liquibase modules
  (`core`, `icu`, `prosth`); there is no medication Liquibase step. Check no startup
  error about `APP_MIS_DB_*` or `llp.schema_history`.
- `SELECT id, filename, md5sum, dateexecuted FROM DATABASECHANGELOG ORDER BY dateexecuted DESC LIMIT 10;`
  on the three PostgreSQL DBs.
- `SELECT count(*) FROM permissions;` equals the size of `PermissionCatalog` for this
  release (check the code; do not rely on a remembered number).
- Read-only smoke by default: health endpoint, login, required read endpoints, the three
  PostgreSQL startup/migration logs, SQL Server medication datasource validation, and a
  successful MIS read. Do not create or modify real clinical records or production SQL
  Server `llp` rows as a smoke test. If a write test is required, use only an explicitly
  approved controlled test record and a documented cleanup procedure; never use a real
  patient's chart for synthetic testing and never run local/test processes against the
  production `DoctorEleks` credentials.
- HTTP smoke over HTTPS (`https://supercare.superhumans.com`): `/` → 200, the new
  `assets/index-*.js` referenced by `index.html` → 200, `/api/users/me` → 401 (expected
  without a session). The local `/actuator/health` is auth-protected and returns 401 by
  design — do not treat that as a failure.
- Have the human operator verify the production user roster against the approved roster.
  Do not assume demo accounts or expose user credentials in the agent session. Confirm no
  test-user seed variables are configured.
- Confirm expected audit behavior using the approved smoke procedure; do not create a
  clinical write solely to manufacture an audit event.
- Confirm an MIS read succeeded using status/latency metadata only; do not expose patient
  identifiers or response payloads in agent output, logs shared outside the operator team,
  or artifacts.

## Restore vs forward-fix

A restore **discards every write after the dump**, which here means clinical data.

- **Forward-fix (preferred)** when the app is up or can start, data is intact, and a new
  changeset or code fix can correct it.
- **Restore** only when the release corrupted or lost data, or the schema is in a state a
  forward-fix cannot safely repair. Quantify the write window that will be lost and get
  explicit human sign-off first.
- Recovery targets (RPO/RTO) are **not defined**. The runbook implies low RPO for a
  medical system, but that is a recommendation. Ask the owner before recommending a
  restore on timing grounds.

For an upgrade, PostgreSQL rollback mechanics follow runbook Appendix E (restores are
destructive, so require explicit human sign-off and run them only with that approval): stop
the app; for each of the three PostgreSQL DBs (`core`, `icu`, `prosth`) drop/recreate and
`pg_restore --clean --if-exists --no-owner --no-privileges`; restore the previous JAR;
start; verify. `DATABASECHANGELOG` is inside each dump, so restore all three PostgreSQL DBs
from the **same** pre-deploy set. Those three restores are not atomic with each other or
with SQL Server. SQL Server `DoctorEleks` (`llp`/`llp_transfer`) restoration is DBA-owned:
coordinate with the DBA, never `pg_restore` anything for med, and never alter/drop `llp`
objects directly. Prior release JARs exist under `/opt/ictc/releases/`, so a code-only
rollback is possible via `ln -sfn`, but only when the previous JAR is compatible with the
current PostgreSQL schemas **and** the installed SQL Server `llp` schema version; a pre-cutover JAR
that still expected PostgreSQL medication storage is not compatible unless the old layout is
explicitly restored with DBA and owner approval.

**PITR:** the runbook includes PostgreSQL WAL-archiving settings (3.2), a pgBackRest
template (D.3), and an abbreviated time-target restore example (D.3). It does not provide a
complete, validated end-to-end PITR recovery procedure. Do not improvise one or assume
WAL/PITR is configured. Until an operator verifies the infrastructure and a complete
recovery procedure, use the documented dump-based recovery path for PostgreSQL only when
the required dumps and a successful restore drill exist. SQL Server `DoctorEleks` backup,
restore and PITR procedures are DBA-owned; do not attempt them with `APP_MIS_DB_*` or
assume they are configured.

## Failure triage

For the on-call quick procedure see runbook 4.5 and Appendix E. No escalation contact is
defined yet.

| Symptom | First action |
|---|---|
| `ChecksumMismatchException` | STOP. Never change the meaning of an applied changeset or edit `DATABASECHANGELOG`. Compare the deployed/source version and recorded checksums; verify all three PostgreSQL DBs (`core`, `icu`, `prosth`) for changes already applied by this release. On an upgrade, use the previous JAR only if it exists and is compatible with the PostgreSQL schemas and SQL Server `llp` schema; otherwise escalate and assess the approved recovery plan. If the source file was accidentally altered, recover the exact version matching the recorded checksum from trusted history/release artifacts, then put any intended schema change in a new changeset. Restore only if there is evidence of data change and after quantifying lost writes. |
| Error inside a changeset at startup | PostgreSQL DDL is transactional, so the failed changeset normally rolls back and is not recorded. Fix the source in a new change; commit only if requested, and never amend. Exception: `runInTransaction:false` changesets can apply partially; inspect the index state and use only the reviewed Liquibase rebuild/recovery path. Do not manually clean up with `psql` DDL. SQL Server medication schema errors are handled by the DBA package rehearsal/forward package, not by manual T-SQL. |
| Startup hangs on Liquibase / cannot acquire change log lock | A crash mid-migration can leave `DATABASECHANGELOGLOCK` held in a PostgreSQL module DB. Stop and escalate to the responsible database operator using the organization's incident path. The project docs contain no reviewed lock-release procedure or named approver; do not draft or run unlock SQL until the operator confirms the instance is inactive and supplies an approved procedure. The medication sheet has no Liquibase lock. |
| One DB migrated, another failed | Decide explicitly: restore all three PostgreSQL DBs from one dump set, or confirm the running version tolerates the mix; verify SQL Server `llp.schema_history` separately with the DBA. |
| Startup aborts in `prod` naming seed or JWT | The guards worked. Fix the env value (name only); do not weaken the guard. |
| Startup reports `Missing APP_MIS_DB_URL`, `Invalid APP_MIS_DB_URL`, or `LLP SQL Server unavailable or incompatible schema` | The medication SQL Server datasource failed validation. Check with the operator that `APP_MIS_DB_URL`, `APP_MIS_DB_USERNAME`, `APP_MIS_DB_PASSWORD` exist in the environment (names only; never print values), the URL format matches the expected `jdbc:sqlserver://…;databaseName=DoctorEleks;encrypt=true` rules, and the DBA confirms connectivity and the expected schema version. Check JDBC session options against `MedicationSqlServerConnection.sessionOptionsValid`. Do not bypass checks or weaken `llp-mssql-lab`. |
| SQL Server `llp.schema_history` digest/version mismatch / `verify.sql` failure | STOP; DBA-owned schema drift or wrong package. Do not edit `schema_history`, do not run ad-hoc DDL, and do not let the app connect to an unexpected version; get the DBA to apply the SHA-256-verified package or restore their backup. |
| Change does not seem to apply / old behavior after deploy | Suspect a stale fat JAR (nested Maven modules). Rebuild with `clean package`. Also check the `include` line exists (PostgreSQL) or that the DBA applied the required verified install or upgrade packages (SQL Server). |
| Business regression (data wrong) | Apply "Restore vs forward-fix"; record the forward-fix as new changesets (PostgreSQL) or a new DBA package (SQL Server). |
| Slow query after deploy | PostgreSQL modules: `pg_stat_statements`; check no `INVALID` index (`pg_index.indisvalid`). Medication sheet: ask the DBA for SQL Server query-store/DMV diagnostics; do not apply ad-hoc indexes. |

## Runbook reference and precedence

Read `docs/Production-Deployment-Runbook.md` for detail, by trigger:
- Env template, DB creation, MIS check: Part 1, Appendix A. Written as first-deploy
  guidance; production is already live, so use it as reference when rebuilding a host or
  changing environment configuration.
- systemd unit: Appendix B. nginx: Appendix C. Backup job/timer/pgBackRest: Appendix D
  (not yet installed in production — only manual pre-deploy dumps for the three PostgreSQL
  DBs exist).
- Rollback steps: Appendix E. Backup layers, retention, monthly drill: Part 3 (proposal).
- Medication-sheet SQL Server contract/package: `docs/LLP-DBA.md`,
  `db/mssql/llp/DoctorEleks.md`, `db/mssql/llp/README.md`, and `docker/mssql/README.md`
  (local Docker lab, `APP_MIS_DB_*`, schema version 4, DBA install and upgrade packages).

**Use the stricter safety rule when this skill and the runbook disagree; do not treat this
skill as overriding higher-level instructions.** Known runbook defects: example
changesets in 2.2 bundle several steps in one changeset; E.5 reuses `split-core:7`; 2.5
calls `pg_restore` "low risk" without mentioning the lost writes; §3.2 recommends WAL
archiving but gives no PITR procedure; 1.3 lists the `APP_MIS_API_*`
variables twice; and it says nothing on `DATABASECHANGELOGLOCK`, `runInTransaction:false`
or `lock_timeout`. Older runbook sections still contain stale PostgreSQL-medication
references (`my_fullstack_med`, `APP_DATASOURCE_MED_*`, `medLiquibase`, `data-med.sql`) —
they are invalid for ЛЛП: use the SQL Server DBA package and `APP_MIS_DB_*` above and
never `pg_dump`/`pg_restore` a medication PostgreSQL DB. Appendix D.3 has an abbreviated
pgBackRest time-target restore command, but not a validated end-to-end PITR procedure. The
former first-deploy TLS mismatch (embedded HTTPS in the `prod` profile vs plain-HTTP nginx
proxy) was resolved in epic #344/P0 #345: embedded SSL is off, TLS terminates at nginx, and
the prod deploy was verified over that design — the blocker note is retired, not deleted,
as history. Retention (7d local / 4m NAS / 1y offsite, WAL 30d) is a proposal.

## Anti-patterns (reject these)

- Editing `core/003-role-permissions.sql` (or any applied file) to add a row.
- `psql` DDL "quickly" and "writing the changeset tomorrow".
- Leaving seeding on, or the dev JWT secret, in prod (the guards are a backstop, not a plan).
- `ON CONFLICT DO UPDATE` in migration INSERTs.
- `liquibase:rollback` against a production database.
- `DROP COLUMN` in the same release as code that still reads it.
- `CREATE INDEX CONCURRENTLY` without `runInTransaction:false`.
- `TRUNCATE`, `VACUUM FULL` (holds `ACCESS EXCLUSIVE` for the whole run), plain `REINDEX`
  (use `REINDEX CONCURRENTLY`) during business hours.
- Restoring a dump without stating which writes will be lost.
- Implementing any MIS write method or any LDAP write.
- Shipping a build that was not `clean package`.
- Re-adding PostgreSQL `app.datasource.med` / `APP_DATASOURCE_MED_*` / `medLiquibase` or
  `data-med.sql` for the medication sheet; ЛЛП is SQL Server-only via `APP_MIS_DB_*`.
- `pg_dump`/`pg_restore`/`psql` against `my_fullstack_med` or any PostgreSQL medication DB.
- Running ad-hoc T-SQL/SSMS DDL or DML on `DoctorEleks` outside the DBA
  install or upgrade packages in `db/mssql/llp/`; touching `dbo`, MIS objects, `llp.schema_history`
  or `llp_transfer`; creating/altering logins, users, roles or grants.
- Hand-editing generated packages, changing released manifest entries or migrations,
  or applying a package whose SHA-256 differs from the recorded digest.
- Connecting from local/test/agent code to real MIS `DoctorEleks` with saved production
  `APP_MIS_DB_*` credentials, printing those values, or weakening `llp-mssql-lab` checks
  (`LLPLab`, `llp_test`, `synthetic-v1`, local MIS stub) to make local start pass.
