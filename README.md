# Supercare

[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1.0-6DB33F?logo=springboot)](https://spring.io/projects/spring-boot)
[![Java](https://img.shields.io/badge/Java-25-ED8B00?logo=openjdk)](https://jdk.java.net/25/)
[![React](https://img.shields.io/badge/React-19-61DAFB?logo=react)](https://react.dev/)
[![TypeScript](https://img.shields.io/badge/TypeScript-6.0-3178C6?logo=typescript)](https://www.typescriptlang.org/)
[![Vite](https://img.shields.io/badge/Vite-8.1-646CFF?logo=vite)](https://vite.dev/)
[![Base UI](https://img.shields.io/badge/Base%20UI-1.6-0054FF?logo=baseui)](https://base-ui.com/)
[![Tailwind CSS](https://img.shields.io/badge/Tailwind%20CSS-4.3-38BDF8?logo=tailwindcss)](https://tailwindcss.com/)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-4169E1?logo=postgresql)](https://www.postgresql.org/)
[![License](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

> **Supercare** is a full-stack electronic medical record platform. Its ICU chart module implements the Ukrainian standard form **003-15/о «Карта інтенсивної терапії»**. Enables doctors and nurses to digitally manage patient ICU charts — including hourly vital sign tracking, fluid balance monitoring, prescription management, clinical scale assessments, PDF generation (A4 landscape, Times New Roman), and digital signing workflows. The platform also hosts the medication sheet, prosthetics manufacturing, shift handover, equipment checks and administration modules.

**Also includes: Prosthetics Manufacturing Module** — A workflow management system for prosthetics production (from order selection → template selection → step-by-step wizard → PDF reports), with role-based access (PROSTHETIST / PROSTHETICS_ADMINISTRATOR).

---

## Features

The [medication SQL Server lab](docker/mssql/README.md) exercises the existing monolith with synthetic data in Docker Desktop. The medication sheet is SQL Server-only: local launch uses Docker `LLPLab`, production uses the real MIS `DoctorEleks` via saved `APP_MIS_DB_*` environment variables. See the [schema package and release prerequisites](db/mssql/llp/README.md). The standalone [transfer and verification tool](tools/llp-transfer/README.md) rehearses the lab copy with durable checkpoints and an independent comparison; it is not part of the runtime.

- **Form 003-15/о compliant** — Electronic ICU chart matching the Ukrainian paper standard
- **PDF Generation** — A4 landscape with tabular layout, Times New Roman font, all card sections
- **Local PDF Storage** — PDFs are stored as binary in the local database and downloaded/printed in-module (transfer to MIS is banned — MIS stays read-only)
- **Single-Page Layout** — Two-column design (table + resizable sidebar via left-edge drag), all sections always visible, no tabs/accordions

### For AUDITOR
- **Audit Log Viewer** — Read-only access to paginated audit logs with filters
- **Patient Data** — Read-only view of episodes and clinical data

### For Doctors / HOD
- **Episode Dashboard** — View all active ICU episodes with patient names and status
- **Episode Creation** — Search patients from the hospital information system (MIS) and create new episodes
- **Clinical Day Timeline** — Visual timeline of all clinical days per episode with status (OPEN, NURSE_SIGNED, DOCTOR_SIGNED, REOPENED)
- **Hourly Vital Signs** — Full 24-hour vital sign tables with color-coded completion status
- **Prescription Management** — Create and cancel medication/lab orders with dose, route, frequency
- **Prescription Dashboard** — Department toggle (Хірургія/Реабілітація), sortable patient table, search filter; patient roster served by the MIS (filterable by `?module=medication` departments 19/37)
- **Prescription Grid** — Inline 21-day spreadsheet with 7-day scroll window, color-coded cells (blue=planned, green=completed, purple=cancelled), click-to-edit dose editing
- **Drug-Interaction Alert** — Persistent contextual alert above the grid for planned-overlap interactions (#304/#350–#355): max-severity summary (critical/high/medium, low config-only) with an expandable per-pair list (drug names + description + overlap dates), one-time slide-in animation (gated by `prefers-reduced-motion`), per-severity row marks (accent border + tint, icon + label badge, severity-colored overlap-cell borders), hover/focus/click «Показати в таблиці» pair focus ring, assertive screen-reader announcements on detect/escalation only; never blocks planning
- **Actual Administration / Dispensing Time** — At execution the nurse records the real time of administration (and optionally of dispensing) to the second; the planned day/period/dose stay untouched (#443). The fact is shown in the cell tooltip with a «(уточнено вручну)» marker; a doctor/HOD can correct it later with a mandatory reason and an optimistic lock (409 on a stale version, append-only audit) — `PRESCRIPTION_ACTUAL_TIME_EDIT` (#444/#446)
- **Clinical Scale Assessments** — Record and view APACHE II, SOFA, RASS, CAM-ICU, Braden scores
- **Medical Notes** — Add typed clinical notes per day
- **Digital Sign-Off** — Two-stage signing workflow (nurse → doctor/HOD), triggers PDF generation
- **PDF Export** — Auto-generated professional PDF for each signed day
- **Fluid Balance** — Calculated intake/output per hour with cumulative totals
- **Reopen Workflow** — HOD can reopen a signed day for corrections

### For Nurses
- **Episode List** — View all active episodes with patient names
- **Hourly Vital Sign Entry** — Enter vitals for each hour with HTML5 validation (min/max ranges)
- **Hour Selector** — Visual 24-hour strip with color-coded completed/missed/current hours
- **Fluid Balance** — View intake, output, daily and cumulative balance
- **Nurse Sign-Off** — First stage of the two-stage signing workflow
- **Prescription Execution** — Execute medication doses inline with a 2-factor authorization popover. The second nurse is asked ONLY for the MIS medicine category 7 (antibiotics); every other known category is executed by a single nurse, and an unknown category fails closed (the second nurse stays mandatory) (#467/#468)
- **Actual Time Capture** — While executing a dose, fix the real time of administration (and optionally of dispensing) to the second; the value is stored as a naive local timestamp and shown in the cell tooltip (#443)

### For Prosthetists / Prosthetics Administrators
- **Prosthetics Dashboard** — View own flow instances with status filters (Active, Paused, Completed, Failed)
- **Setup Wizard** — Patient search (from local mock DB) → Order selection → Order review (recipe PDF) → Template selection → Instance creation
- **Execution Wizard** — Step-by-step guided workflow with validation (measurements, anamnesis, manufacturing, file uploads). Every upper-limb step (`TP-UL-01` / `TP-UL-02`) is preceded by a standalone PPE screen (photos + «Готово», no checkboxes) that confirms the protective equipment and then reveals the step. The upper-limb measurement step is a three-panel blank: 10 fields on the left diagram, 5 on the top-right stump schematic (2 squares + 3 circles, a second view of 5 of the same keys), 7 on the bottom-right diagram — 22 inputs over 17 unique keys — plus an exclusive R / L / BILATERAL side selector and 4 optional millimetre fields. At least 3 diagram values are required
- **Pause/Resume** — Timer-aware pausing with categorized reasons (operative intervention, VLC passing, went abroad, reamputation)
- **Failure Handling** — Failure snapshot capture (allowlisted category, description, attachments); FAILED is terminal (no replacement)
- **PDF Reports** — Recipe PDF (order review), Instance PDF (Done screen), Failure PDF (Failed screen)
- **Evidence Upload** — Image/PDF uploads (10 MB limit) per step
- **Production Monitoring** — Read-only manufacturing overview at `/prosthetics/production`: 9 KPI cards, status/assignee/overdue filters, work-item table with pagination, detail drawer, team workload, attention queue, editable overdue/stale normatives, throughput area chart (`recharts`)

### For Equipment Workers / Managers
- **Equipment check** - Mobile-first weekly/extra checklist per room: all active items for a weekly check, a partial selection for an extra check, fault note up to 1000 characters, immutable server-owned snapshot.
- **Journal and A4 print** - Kyiv-day journal grouped by room, selected/period print of form ЗП-СОП-14-14/05, corrected-sheet print.
- **Corrections** - Append-only revision with a mandatory reason, conflict detection between editors, history.
- **Room inventory** - Add, move, return the latest movement, replace or retire an item; stable IDs and append-only movements/retirements.
- **Schedule** - Europe/Kyiv check/reminder days and time, revisioned save, effective-day history, separate fault/missed recipient lists, read-only preview and one explicitly confirmed test letter per action.
- **Manager report** - Current state, period faults, lateness/misses, weekly plan, per-item timeline.
- **Personal access** - `NONE` / `WORKER` / `MANAGER` in addition to the role matrix; re-login applies a changed level.
- **Build verification** - All branches including main with matching build/live SHA and repository root; no card, route, API, DB changes or mail in OFF builds.

### Global UI
- **GlobalLayout** - Unified AppBar header with dynamic route-based titles for all pages
- **Dark/Light Theme** — Default light mode with global toggle in header
- **App Selector** — Choose between ICU Chart, Prescription Sheet, and Prosthetics Manufacturing modules

### Automated
- **Audit Logging** — All entity operations are logged with user, timestamp, and diff
- **Optimistic Locking** — JPA `@Version` prevents concurrent edit conflicts

---

## Tech Stack

### Backend
| Technology | Version | Purpose |
|---|---|---|
| Java | 25 | Runtime |
| Spring Boot | 4.1.0 | Application framework |
| Spring Data JPA | — | ORM / database access |
| Spring Security | — | JWT-based authentication |
| PostgreSQL | 16 | Relational database |
| Hibernate | — | JPA implementation |
| jjwt | 0.13.0 | JWT token handling |
| iText 8 | 8.0.5 | PDF generation |
| Lombok | — | Boilerplate reduction |
| Maven | — | Build tool |

### Frontend
| Technology | Version | Purpose |
|---|---|---|
| React | 19.2.7 | UI framework |
| TypeScript | 6.0 | Type-safe JavaScript |
| Vite | 8.1 | Build tool / dev server |
| Base UI | 1.6 | Headless UI primitives (shadcn-style components) |
| Tailwind CSS | 4.3 | Utility-first styling |
| Axios | 1.18 | HTTP client |
| React Router DOM | 7.18 | Client-side routing |
| Sonner | 2.0 | Toast notifications |
| Day.js | 1.11 | Date manipulation |
| Recharts | 3.10.1 (exact pin) | Throughput area chart on the production monitoring page |
| Oxlint | 1.73 | Linter |
| Vitest | 3.2 | Unit testing |

### E2E Testing
| Technology | Version | Purpose |
|---|---|---|
| Playwright | 1.61 | Browser automation |


---

## Architecture

```
┌──────────────┐     HTTP/JSON      ┌──────────────┐     JDBC      ┌────────────┐
│   Frontend   │ ◄──────────────────► │   Backend    │ ◄────────────► │ PostgreSQL │
│  (React 19)  │   localhost:5173     │ (Spring Boot)│  localhost:5432│    16      │
│              │                      │ localhost:8085│               │            │
│  Vite Dev    │    JWT Bearer Auth   │              │               │            │
│  Server      │                      │  JWT Filter  │               │            │
└──────────────┘                      └──────┬───────┘               └────────────┘
                                              │
                                      ┌───────┴───────┐
                                      │  MIS API      │
                                      │ (Doctor Eleks)│
                                      └───────────────┘
```

- Frontend communicates via RESTful JSON APIs with JWT Bearer auth
- Backend integrates with MIS via a single `MisService` implementation (`MisServiceImpl` → real MIS API through `MisApiClient`; read-only, no mock implementations)
- Scheduled tasks handle day transitions and escalation checks
- **Module boundaries are enforced**: backend ArchUnit test (`backend/app/src/test/java/com/superhumans/architecture/ModuleBoundaryTest.java`) restricts the feature modules (`medication-sheet`, `prosthesis-manufacturing`) to a shared platform allowlist; frontend oxlint rules (`frontend/.oxlintrc.json` `no-restricted-imports`) forbid cross-feature imports
- **Audit v2 is implemented** (#329–#338; handover integration #514–#518): the canonical store (`audit_events` + `audit_event_targets`) lives in `my_fullstack_core`, every feature module has its own transactional outbox (`icu`, `medication`, `prosthetics`, `handover`) relayed at-least-once by a shared relay, retention/archive and coverage gates are part of the build, and the admin console («Журнал аудиту» → «Події (Audit v2)») filters by module, including `handover`. The live catalog has **160** atomic actions; design/decision history is in [`docs/Audit-Improvement-Plan.md`](docs/Audit-Improvement-Plan.md) and the coverage registry is `backend/icu-chart/src/test/resources/audit-action-coverage.json`.
- **Prosthetics Manufacturing** is a separate backend module (`prosthesis-manufacturing`) with its own entities, services, and REST endpoints under `/api/prosthesis-manufacturing`, with local mirror tables that take patient/order demographics from MIS

---

## Prerequisites

- **JDK** 25
- **Node.js** 20 or later, **npm** 10+
- **PostgreSQL** 16
- **Maven** 3.9+ (or use `mvnw`)
- **Docker** (not required — integration tests run against a local/CI PostgreSQL 16)

---

## Getting Started

### 1. Database

The application uses **3 PostgreSQL databases** for core, ICU and prosthetics plus a **SQL Server** database for the Medication Sheet (Docker `LLPLab` locally; the real MIS `DoctorEleks` in production via saved `APP_MIS_DB_*` environment variables):

| Database | Module | Purpose / contents |
|---|---|---|
| `my_fullstack_core` | COMMON (single-deployment core) | Users & authentication, dynamic RBAC (`permissions` + `role_permissions` matrix), audit log (`audit_logs`), system settings and reference values |
| `my_fullstack_icu` | ICU Chart | Episodes, clinical days, hourly records, medical orders & executions, notes, clinical scale results, signatures, generated PDFs, labs, ventilation, patient state, fluid balance |
| SQL Server `LLPLab` (local Docker) / `DoctorEleks` (prod) | Medication Sheet | Prescription lists/items/days/parts/executions/signatures, vital sign lists, drug-interaction catalog — schemas `llp` and `llp_transfer` |
| `my_fullstack_prosth` | Prosthetics Manufacturing | Patients, orders, flow templates, flow instances & step executions, failure snapshots, evidence files, defect (brak) events & branches |
| `my_fullstack_db` | — (bootstrap only, **not used by the app**) | Default database auto-created by the PostgreSQL Docker service container in CI (`POSTGRES_DB` env var, required by the image); the application never connects to it — all CI jobs create the real databases above inside that container |

Create the 3 PostgreSQL application databases:

```bash
psql -U postgres -c "CREATE DATABASE my_fullstack_core;"
psql -U postgres -c "CREATE DATABASE my_fullstack_icu;"
psql -U postgres -c "CREATE DATABASE my_fullstack_prosth;"
```

For local development the Medication Sheet SQL Server and its schema are started from `docker/mssql/` (see `docker/mssql/README.md`).

`run-test.ps1` / `run-full-test.bat` create any missing databases automatically before starting the servers.

### 2. Backend

```bash
cd backend
mvn clean package -DskipTests
# Local: loads APP_MIS_DB_* from docker/mssql/.env and uses Docker SQL Server for the Medication Sheet
pwsh -NoProfile -File ../docker/mssql/start-local.ps1
# Starts on http://localhost:8085
```

### 3. Frontend

```bash
cd frontend
npm install
npm run dev
# Starts on http://localhost:5173
```

Open **http://localhost:5173** and log in with seed credentials.

---

## Configuration

Backend settings in `backend/common/src/main/resources/application.yml`:

```yaml
server:
  port: 8085

app:
  datasource:
    core:
      url: jdbc:postgresql://localhost:5432/my_fullstack_core
      username: postgres
      password: admin
    icu:
      url: jdbc:postgresql://localhost:5432/my_fullstack_icu
      username: postgres
      password: admin
    prosth:
      url: jdbc:postgresql://localhost:5432/my_fullstack_prosth
      username: postgres
      password: admin
  seed-data:
    enabled: true        # run data-{core,icu,med,prosth}.sql at boot
  jwt:
    secret: <base64-secret>
    expiration-ms: 86400000
  mis:
    api:
      base-url: http://localhost:9090
      run-path: /api/run
```

Every PostgreSQL datasource can be overridden with environment variables: `APP_DATASOURCE_<CORE|ICU|PROSTH>_<URL|USERNAME|PASSWORD>`. Schema is managed by Liquibase (`db/changelog/db.changelog-master-{core,icu,prosth}.yaml`). The Medication Sheet is SQL Server only: it reads `APP_MIS_DB_URL`, `APP_MIS_DB_USERNAME`, `APP_MIS_DB_PASSWORD` and expects the versioned `llp`/`llp_transfer` schema (lab package for local Docker, DBA package for the real MIS).

Equipment mail uses the existing Spring Mail component. Configure it only through environment names: `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD`, `SPRING_MAIL_PROPERTIES_MAIL_SMTP_AUTH`, `SPRING_MAIL_PROPERTIES_MAIL_SMTP_STARTTLS_ENABLE`. `SPRING_MAIL_USERNAME` is the sender address. Without it the preview works and the confirmed test letter returns `503`; an SMTP failure returns `502`; `204` means the server accepted the letter, not that the recipient read it. No automatic sending exists.

Frontend API URL in `frontend/src/api/client.ts`:

```typescript
const API_BASE = 'http://localhost:8085/api';
```

---

## Running the Application

### Development

```bash
# Terminal 1 — Backend
cd backend && mvn -pl app spring-boot:run

# Terminal 2 — Frontend
cd frontend && npm run dev
```

### API Documentation (Swagger UI)

Once the backend is running, access the interactive API documentation:

- **Swagger UI**: http://localhost:8085/swagger-ui.html
- **OpenAPI JSON**: http://localhost:8085/api-docs
- **OpenAPI YAML**: http://localhost:8085/api-docs.yaml

> Note: API docs are disabled in the `prod` profile for security.

### Production

```bash
cd frontend && npm run build          # outputs to frontend/dist/
cd ../backend && mvn clean package -DskipTests
java -jar app/target/app-*.jar
```

### Equipment checks — local ON/OFF

The module runs on main and other Git checkouts. Build and run the backend from the same checkout at the same commit.

```bash
# ON: matching build/live SHA and repository root
git rev-parse HEAD
cd backend && mvn -pl app -am clean package -DskipTests
cd ../frontend && npm run build
cd ../tests && npx playwright test --project=equipment-chromium

# OFF: build with Git unavailable; use fresh DBs
# PATH contains no git -> provenance metadata enabled=false
cd backend && mvn -pl app -am clean package -DskipTests
# OFF backend: /api/equipment-checks/* -> 404, no equipment tables/permissions/mail
# OFF frontend: no Equipment* chunks, no card/tab
cd tests && npx playwright test -c equipment-off.config.ts
```

Prerequisites: PostgreSQL 16, four databases, `APP_LDAP_ENABLED=false` for isolated runs, `tests/mis-stub` on `:9099`, Mailpit/local SMTP only for transport checks, and the 9 `APP_TEST_USERNAME*`/`APP_TEST_PASSWORD*` accounts. Never use production, real MIS, corporate AD or real mail for automated runs.

---

## API Endpoints

### Authentication
| Method | URL | Auth | Description |
|---|---|---|---|
| `POST` | `/api/auth/login` | No | Login; sets httpOnly JWT cookie and returns the same JWT in the JSON body for Bearer API clients, plus user info |

### Episodes (replaces legacy ICU cards)
| Method | URL | Auth | Description |
|---|---|---|---|
| `GET` | `/api/episodes` | Yes | Search episodes by patientId / status |
| `GET` | `/api/episodes/{id}` | Yes | Get episode by ID |
| `POST` | `/api/episodes` | Yes | Create episode |
| `PATCH` | `/api/episodes/{id}` | Yes | Update episode |
| `POST` | `/api/episodes/{id}/close` | Yes | Close episode |
| `GET` | `/api/episodes/{id}/clinical-days` | Yes | List clinical days for episode |

### Patients (MIS)
| Method | URL | Auth | Description |
|---|---|---|---|
| `GET` | `/api/patients` | Yes | Search patients by query (name, card#, phone) |
| `GET` | `/api/patients/{id}` | Yes | Get patient by ID |
| `GET` | `/api/patients/pool` | Yes | Paged pool of all MIS patients (query + stay-status filter limited to `PRG/PLN/MOV`, epic #339) |

### Clinical Days
| Method | URL | Auth | Description |
|---|---|---|---|
| `GET` | `/api/clinical-days/{id}` | Yes | Get clinical day |
| `POST` | `/api/clinical-days` | Yes | Create clinical day |
| `PATCH` | `/api/clinical-days/{id}` | Yes | Update clinical day |
| `POST` | `/api/clinical-days/{id}/sign/nurse` | Nurse | Nurse sign-off |
| `POST` | `/api/clinical-days/{id}/sign/doctor` | Doctor/HOD | Doctor sign-off |
| `POST` | `/api/clinical-days/{id}/reopen` | HOD | Reopen signed day |

### Hourly Records
| Method | URL | Auth | Description |
|---|---|---|---|
| `GET` | `/api/clinical-days/{id}/hourly-records` | Yes | List hourly records |
| `POST` | `/api/clinical-days/{id}/hourly-records` | Yes | Create hourly record |
| `PATCH` | `/api/hourly-records/{id}` | Yes | Update hourly record |

### Medical Orders
| Method | URL | Auth | Description |
|---|---|---|---|
| `GET` | `/api/clinical-days/{id}/orders` | Yes | List orders |
| `POST` | `/api/clinical-days/{id}/orders` | Doctor | Create order |
| `PATCH` | `/api/orders/{id}` | Doctor | Update order |
| `POST` | `/api/orders/{id}/cancel` | Doctor | Cancel order |

### Order Executions
| Method | URL | Auth | Description |
|---|---|---|---|
| `GET` | `/api/orders/{id}/executions` | Yes | List executions |
| `POST` | `/api/orders/{id}/execute` | Nurse | Execute order |
| `PATCH` | `/api/executions/{id}` | Yes | Update execution |

### Medical Notes
| Method | URL | Auth | Description |
|---|---|---|---|
| `GET` | `/api/clinical-days/{id}/notes` | Yes | List notes |
| `POST` | `/api/clinical-days/{id}/notes` | Yes | Create note |
| `PATCH` | `/api/notes/{id}` | Yes | Update note |

### Clinical Scales
| Method | URL | Auth | Description |
|---|---|---|---|
| `GET` | `/api/scales` | Yes | List available scales |
| `GET` | `/api/clinical-days/{id}/scales` | Yes | Get scale results for clinical day |
| `POST` | `/api/clinical-days/{id}/scales` | Yes | Create scale result |
| `PATCH` | `/api/scales/{id}` | Yes | Update scale result |
| `GET` | `/api/episodes/{episodeId}/scales` | Yes | Get episode-level scale results |
| `POST` | `/api/episodes/{episodeId}/scales` | Yes | Create episode-level scale result |
| `POST` | `/api/episodes/{episodeId}/scales/calculate` | Yes | Calculate and save scale from raw data |

### Fluid Balance
| Method | URL | Auth | Description |
|---|---|---|---|
| `GET` | `/api/clinical-days/{id}/fluid-balance` | Yes | Get balance items |
| `POST` | `/api/clinical-days/{id}/fluid-balance/recalculate` | Yes | Recalculate balance |

### PDF
| Method | URL | Auth | Description |
|---|---|---|---|
| `GET` | `/api/clinical-days/{id}/pdf` | Yes | Get latest generated PDF |
| `POST` | `/api/clinical-days/{id}/pdf` | Yes | Generate PDF |
| `GET` | `/api/clinical-days/{id}/pdf/file` | Yes | Serve stored PDF bytes (`application/pdf`); the `/pdf/status` transfer endpoint was removed in #269 |

### Users
| Method | URL | Auth | Description |
|---|---|---|---|
| `GET` | `/api/users/me` | Yes | Current user |
| `GET` | `/api/users/doctors` | Admin | List doctors |
| `GET` | `/api/users/nurses` | Admin | List nurses |

### Prescriptions — Medication Sheet (Листок лікарських призначень)
| Method | URL | Auth | Description |
|---|---|---|---|
| `GET` | `/api/prescriptions?patientId=` | Yes | List prescriptions for patient |
| `GET` | `/api/prescriptions/{id}` | Yes | Get prescription by ID |
| `POST` | `/api/prescriptions` | Doctor/HOD | Create prescription list |
| `DELETE` | `/api/prescriptions/{id}` | Doctor/HOD | Delete prescription |
| `POST` | `/api/prescriptions/{id}/close` | Doctor/HOD | Close prescription |
| `GET` | `/api/prescriptions/{listId}/items` | Yes | List prescription items |
| `POST` | `/api/prescriptions/{listId}/items` | Doctor/HOD | Add medicine item (auto-creates 21-day grid) |
| `DELETE` | `/api/prescriptions/items/{itemId}` | Doctor/HOD | Remove item |
| `POST` | `/api/prescriptions/items/{itemId}/days` | Doctor/HOD | Add next day (max day date + 1) with 4 unplanned day parts |
| `DELETE` | `/api/prescriptions/items/{itemId}/days/{dayId}` | Doctor/HOD | Remove a day (422 if any day part is completed or it is the last remaining day) |
| `PUT` | `/api/prescriptions/day-parts/{id}/plan` | Doctor/HOD | Plan dose for day part |
| `PUT` | `/api/prescriptions/day-parts/{id}/cancel` | Doctor/HOD | Cancel medication («Відмінити препарат»; 422 if not planned or completed) |
| `PUT` | `/api/prescriptions/day-parts/{id}/replan` | Doctor/HOD | Restore cancelled dose to planned, keeping the dose (422 if not cancelled or completed) |
| `PUT` | `/api/prescriptions/day-parts/{id}/cancel-assignment` | Doctor/HOD | Reset one period cell to unplanned, siblings untouched (422 if completed) |
| `PUT` | `/api/prescriptions/day-parts/{id}/complete` | Nurse/HOD | Complete day part — the same two-person contract as `execute`; creates the execution record (#359) |
| `POST` | `/api/prescriptions/day-parts/{id}/execute` | Nurse/HOD | Execute dose. The second person is another NURSE (login + password of the witness, never the executor) and is required ONLY for the MIS medicine category 7 — any other known category is executed by a single nurse, an unknown category fails closed (the second nurse stays mandatory). The category is resolved by the server from the MIS catalog when the medicine is added; the client never supplies it. Optional `administeredAt`/`dispensedAt` record the actual times (#443/#467/#468) |
| `PUT` | `/api/prescriptions/executions/{executionId}/actual-time` | `PRESCRIPTION_ACTUAL_TIME_EDIT` | Correct the recorded actual administration/dispensing time — mandatory reason + optimistic lock (409 on a stale version); append-only audit (#444/#446) |
| `GET` | `/api/prescriptions/medicine-catalog?keyword=` | Yes | Medicine catalog search |
| `GET` | `/api/prescriptions/{listId}/pdf/info` | `PATIENT_VIEW` | Page count + file name (no PII) |
| `POST` | `/api/prescriptions/{listId}/pdf/file` | `PATIENT_VIEW` | Generate + download the Form №003-4/о ZIP (renders once, no cached-bytes mutation, #370/#412) |
| `POST` | `/api/prescriptions/{listId}/pdf/pages/{pageIndex}` | `PATIENT_VIEW` | Render one sheet as PDF for in-module print (#370) |
| `GET` | `/api/prescriptions/{listId}/interactions` | Yes | Drug-interaction warnings for planned items (non-blocking, #304) |
| `POST` | `/api/admin/drug-interactions/import` | Administrator | Import the drug-interactions dataset (multipart JSON, ≤40 MB, full sync) |
| `GET` | `/api/admin/drug-interactions?severity&query&page&size` | Administrator | Browse the interaction dataset: summary + drugs[] + paged pairs (#305) |

### Prosthetics Manufacturing (Виробництво протезів)

> Upper-limb measurement blank (`TP-UL-01` / `TP-UL-02`) — field contract, panel mapping, units, storage and PDF labels: [`docs/Upper-Limb-Measurement-Form.md`](docs/Upper-Limb-Measurement-Form.md). There are no dedicated endpoints: step values go through `POST .../step-executions/{id}/complete` and come back in `priorStepValues`.
>
> Delegation of process responsibility (`offer`/`accept`/`decline`/`cancel`, 72-hour pending requests, forced reassignment and scoped history): [`docs/Prosthetics-Delegation.md`](docs/Prosthetics-Delegation.md).

| Method | URL | Auth | Description |
|---|---|---|---|
| `GET` | `/api/prosthesis-manufacturing/patients` | PROSTHETIST, PROSTHETICS_ADMIN | Search patients |
| `GET` | `/api/prosthesis-manufacturing/patients/{id}` | PROSTHETIST, PROSTHETICS_ADMIN | Get patient by ID |
| `GET` | `/api/prosthesis-manufacturing/patients/candidates` | PROSTHETIST, PROSTHETICS_ADMIN | Eligible worklist: dept 19/27/37 + 120/121 docs + orders (#259) |
| `GET` | `/api/prosthesis-manufacturing/orders` | PROSTHETIST, PROSTHETICS_ADMIN | List orders |
| `GET` | `/api/prosthesis-manufacturing/orders/{id}` | PROSTHETIST, PROSTHETICS_ADMIN | Get order by ID |
| `POST` | `/api/prosthesis-manufacturing/orders/provision` | PROSTHETIST, PROSTHETICS_ADMIN | Provision order from MIS document |
| `GET` | `/api/prosthesis-manufacturing/orders/{id}/document-url` | PROSTHETIST, PROSTHETICS_ADMIN | MIS document URL for the order |
| `GET` | `/api/prosthesis-manufacturing/orders/repair-documents` | PROSTHETIST, PROSTHETICS_ADMIN | MIS lower-limb repair order documents for select-order (template 346, view-only) |
| `GET` | `/api/prosthesis-manufacturing/templates` | PROSTHETIST, PROSTHETICS_ADMIN | List flow templates |
| `GET` | `/api/prosthesis-manufacturing/templates/{id}` | PROSTHETIST, PROSTHETICS_ADMIN | Get template by ID |
| `POST` | `/api/prosthesis-manufacturing/templates` | PROSTHETICS_ADMIN | Create template |
| `PATCH` | `/api/prosthesis-manufacturing/templates/{id}` | PROSTHETICS_ADMIN | Update template |
| `GET` | `/api/prosthesis-manufacturing/instances` | PROSTHETIST, PROSTHETICS_ADMIN | Compatibility list (first bounded page, default 50) |
| `GET` | `/api/prosthesis-manufacturing/instances/page` | PROSTHETIST, PROSTHETICS_ADMIN | Paged flow instances (`page`, `size` capped at 100) |
| `GET` | `/api/prosthesis-manufacturing/instances/{id}` | PROSTHETIST, PROSTHETICS_ADMIN | Get instance by ID |
| `POST` | `/api/prosthesis-manufacturing/instances` | PROSTHETIST | Create instance from order + template |
| `GET` | `/api/prosthesis-manufacturing/instances/{id}/step-executions` | PROSTHETIST, PROSTHETICS_ADMIN | Get step executions for instance |
| `POST` | `/api/prosthesis-manufacturing/step-executions/{id}/complete` | PROSTHETIST | Complete step execution |
| `PATCH` | `/api/prosthesis-manufacturing/instances/{id}/step-executions/{executionId}` | PROSTHETIST | Update step note (IN_PROGRESS execution only) |
| `POST` | `/api/prosthesis-manufacturing/instances/{id}/backward` | PROSTHETIST | Go back one step (target step must allow backward) |
| `POST` | `/api/prosthesis-manufacturing/instances/{id}/brak` | PROSTHETIST | Report defect at stage 6/9 → branch instance to return stage 1/2/3 |
| `GET` | `/api/prosthesis-manufacturing/instances/{id}/brak-events` | PROSTHETIST, PROSTHETICS_ADMIN | List defect events for instance |
| `GET` | `/api/prosthesis-manufacturing/instances/{id}/branches` | PROSTHETIST, PROSTHETICS_ADMIN | List branch instances |
| `POST` | `/api/prosthesis-manufacturing/instances/{id}/evidence?executionId=` | PROSTHETIST | Upload evidence file (image/PDF, 10 MB limit) |
| `GET` | `/api/prosthesis-manufacturing/instances/{id}/evidence?executionId=` | PROSTHETIST, PROSTHETICS_ADMIN | List evidence files for a step execution |
| `GET` | `/api/prosthesis-manufacturing/instances/{id}/evidence/{fileId}` | PROSTHETIST, PROSTHETICS_ADMIN | Download evidence file |
| `DELETE` | `/api/prosthesis-manufacturing/instances/{id}/evidence/{fileId}` | PROSTHETIST | Delete evidence file (IN_PROGRESS only) |
| `POST` | `/api/prosthesis-manufacturing/instances/{id}/fail` | PROSTHETIST | Fail instance (allowlisted category: defect, materials, component_damage, order_cancelled, patient, other) |
| `POST` | `/api/prosthesis-manufacturing/instances/{id}/pause` | PROSTHETIST | Pause instance (reason: operative intervention, VLC passing, went abroad, reamputation) |
| `POST` | `/api/prosthesis-manufacturing/instances/{id}/resume` | PROSTHETIST | Resume instance |
| `GET` | `/api/prosthesis-manufacturing/instances/{id}/failure-snapshot` | PROSTHETIST, PROSTHETICS_ADMIN | Get failure snapshot |
| `POST` | `/api/prosthesis-manufacturing/instances/{id}/pdf` | PROSTHETIST, PROSTHETICS_ADMIN | Generate and download PDF report for instance |
| `POST` | `/api/prosthesis-manufacturing/evidence-files` | PROSTHETIST | Upload evidence file |
| `GET` | `/api/prosthesis-manufacturing/production` | `PROSTHETICS_PRODUCTION_VIEW` | Production work items, paged (assignee forced to self without `VIEW_ALL`) |
| `GET` | `/api/prosthesis-manufacturing/production/summary` | `PROSTHETICS_PRODUCTION_VIEW` | 9 KPI cards for the dashboard |
| `GET` | `/api/prosthesis-manufacturing/production/attention` | `PROSTHETICS_PRODUCTION_VIEW` | Attention queue, severest first (FAILED > OVERDUE > REPEAT_BRAK > REWORK > STALE > NO_ASSIGNEE) |
| `GET` | `/api/prosthesis-manufacturing/production/team` | `PROSTHETICS_PRODUCTION_VIEW_ALL` | Workload per prosthetist |
| `GET` | `/api/prosthesis-manufacturing/production/{id}` | `PROSTHETICS_PRODUCTION_VIEW` | Work-item detail (patient masked without `PATIENT_VIEW`) |
| `GET` | `/api/prosthesis-manufacturing/production/settings/normative` | `PROSTHETICS_PRODUCTION_VIEW_ALL` | Read overdue/stale normatives |
| `PUT` | `/api/prosthesis-manufacturing/production/settings/normative` | `PROSTHETICS_PRODUCTION_VIEW_ALL` | Update normatives (audited) |
| `GET` | `/api/prosthesis-manufacturing/delegations/incoming` | `PROSTHETICS_INSTANCE_RECEIVE` | Pending/decided requests addressed to the current user |
| `GET` | `/api/prosthesis-manufacturing/delegations/outgoing` | `DELEGATE` or `FORCE_DELEGATE` | Requests created by the current user |
| `GET` | `/api/prosthesis-manufacturing/delegations/eligible-instances?scope=own\|all` | `DELEGATE` (`all`: `FORCE_DELEGATE`) | Transferable instances with `expectedVersion` |
| `GET` | `/api/prosthesis-manufacturing/delegations/recipients` | `DELEGATE` or `FORCE_DELEGATE` | Active recipients with `RECEIVE` + `STEP_COMPLETE` |
| `POST` | `/api/prosthesis-manufacturing/delegations` | `DELEGATE` or `FORCE_DELEGATE` | Create a pending request (`requestKey`, 1–20 items, optional reason; forced requires reason) |
| `POST` | `/api/prosthesis-manufacturing/delegations/{id}/accept` | module access | Accept; revoking RECEIVE before acceptance yields 422 `DELEGATION_INVALID` |
| `POST` | `/api/prosthesis-manufacturing/delegations/{id}/decline` | `PROSTHETICS_INSTANCE_RECEIVE` | Decline |
| `POST` | `/api/prosthesis-manufacturing/delegations/{id}/cancel` | `DELEGATE` or `FORCE_DELEGATE` | Cancel a pending request (initiator; `FORCE_DELEGATE` may cancel any) |
| `GET` | `/api/prosthesis-manufacturing/instances/{id}/transfers` | module access (owner or team reader) | Scoped canonical-audit history (no `AUDIT_ACCESS` needed) |

### Equipment Checks
> Available on main and other branches with matching build/live SHA and repository root. OFF builds expose none of these routes. All requests need `X-Equipment-Build-Sha` equal to the build SHA; a mismatch is `409 CONFLICT`. Full contract and evidence: [`docs/Equipment-Checks-Implementation-UA.md`](docs/Equipment-Checks-Implementation-UA.md).

| Method | URL | Auth | Description |
|---|---|---|---|
| `GET` | `/api/equipment-checks/access` | ADMINISTRATOR | Personal access directory |
| `PUT` | `/api/equipment-checks/access/{id}` | ADMINISTRATOR | Set `NONE`/`WORKER`/`MANAGER` with revision |
| `GET` | `/api/equipment-checks/catalog` | ADMIN or `EQUIPMENT_CHECK`/`EQUIPMENT_HISTORY` | Active room/item catalog |
| `POST` | `/api/equipment-checks` | ADMIN or `EQUIPMENT_CHECK`/`EQUIPMENT_HISTORY` | Create immutable check snapshot (client UUID, weekly/extra, answers, notes) |
| `GET` | `/api/equipment-checks?from&to` | ADMIN or `EQUIPMENT_HISTORY` | Kyiv-day journal |
| `GET` | `/api/equipment-checks/{checkId}/corrections` | ADMIN or `EQUIPMENT_HISTORY` | Correction history |
| `POST` | `/api/equipment-checks/{checkId}/corrections` | ADMIN or `EQUIPMENT_CORRECT` + `EQUIPMENT_HISTORY` | Append revision with reason |
| `GET` | `/api/equipment-checks/inventory` | ADMIN or `EQUIPMENT_MANAGE` | Room inventory |
| `GET` | `/api/equipment-checks/inventory/movements` | ADMIN or `EQUIPMENT_MANAGE` | Movement history |
| `POST` | `/api/equipment-checks/inventory` | ADMIN or `EQUIPMENT_MANAGE` | Add/move/return (request UUID; return requires latest movement) |
| `GET` | `/api/equipment-checks/inventory/retirements` | ADMIN or `EQUIPMENT_MANAGE` | Replacements/retirements |
| `POST` | `/api/equipment-checks/inventory/retirements` | ADMIN or `EQUIPMENT_MANAGE` | Retire or replace (new ID for replacement) |
| `GET` | `/api/equipment-checks/schedule` | ADMIN or CHECK/HISTORY/MANAGE | Saved schedule and next Kyiv dates |
| `GET` | `/api/equipment-checks/schedule/preview?checkDay&reminderDay&time` | ADMIN or `EQUIPMENT_MANAGE` | Draft schedule preview |
| `PUT` | `/api/equipment-checks/schedule` | ADMIN or `EQUIPMENT_MANAGE` | Revisioned save with effective-day history |
| `GET` | `/api/equipment-checks/report?from&to` | ADMIN or `EQUIPMENT_HISTORY` | Manager report: state, faults, plan |
| `GET` | `/api/equipment-checks/report/{item}/timeline` | ADMIN or `EQUIPMENT_HISTORY` | Per-item state timeline |
| `GET` | `/api/equipment-checks/schedule/recipients` | ADMIN or `EQUIPMENT_MANAGE` | Fault/missed recipient lists |
| `PUT` | `/api/equipment-checks/schedule/recipients` | ADMIN or `EQUIPMENT_MANAGE` | Normalize and save both lists |
| `GET` | `/api/equipment-checks/schedule/notifications?day=` | ADMIN or `EQUIPMENT_MANAGE` | Read-only fault/missed preview |
| `POST` | `/api/equipment-checks/schedule/notifications/test` | ADMIN or `EQUIPMENT_MANAGE` | One confirmed test letter to one address |

### Vital Signs
| Method | URL | Auth | Description |
|---|---|---|---|
| `GET` | `/api/vital-signs?prescriptionListId=` | Yes | Get vital sign days (pure read, empty until the grid is ensured) |
| `GET` | `/api/vital-signs/days/{dayId}/entries` | Yes | Get entries for day |
| `GET` | `/api/vital-signs/grid?prescriptionListId=` | Yes | Get the vitals grid (pure read — never provisions, #365) |
| `POST` | `/api/vital-signs/grid?prescriptionListId=` | `VITALS_ENTER` | Ensure the grid exists (provisions 21 days × 4 periods once, idempotent, audited) |
| `POST` | `/api/vital-signs` | Yes | Create vital sign entry |

### Audit
| Method | URL | Auth | Description |
|---|---|---|---|
| `GET` | `/api/audit` | Admin/AUDITOR | List legacy audit logs |
| `GET` | `/api/audit/{id}` | Admin/AUDITOR | Get legacy audit log entry |
| `GET` | `/api/audit/events` | `AUDIT_ACCESS` / AUDITOR | Audit v2 search: module/action/actor/outcome/target/correlation/period filters, stable pagination |
| `GET` | `/api/audit/events/{auditId}` | `AUDIT_ACCESS` / AUDITOR | Audit v2 detail: targets, children, external calls, recomputed integrity; change values only for `AUDIT_SECURITY_ACCESS`/AUDITOR |
| `GET` | `/api/audit/entities/{entityType}/{entityId}` | `AUDIT_ACCESS` / AUDITOR | Object history from canonical events (oldest first, capped) |

---

## Seed Data

9 users provisioned at boot from environment variables (`APP_TEST_USERNAME1..9` / `APP_TEST_PASSWORD1..9` plus profile/role metadata) by `UserSeedService` — `data-core.sql` carries no user values. The conventional dev set (also exported in the CI E2E job):

| Login | Password | Role |
|---|---|---|
| `doctor1` / `doctor2` | `doctor123` | DOCTOR |
| `nurse1` / `nurse2` | `nurse123` | NURSE |
| `head1` | `head123` | HEAD_OF_DEPARTMENT |
| `admin` | `admin123` | ADMINISTRATOR |
| `prosthetist1` / `prosthetist2` | `doctor123` | PROSTHETIST |
| `prosthetics_admin1` | `doctor123` | PROSTHETICS_ADMINISTRATOR |
| *(backend-only)* | — | AUDITOR |

> ⚠️ **Production (A2):** first-boot provisioning creates these well-known demo credentials. They must be **rotated or disabled before go-live**. Seeding is disabled under the `prod` profile (`app.seed-data.enabled: false`) and the `SeedDataGuard` boot guard refuses to start if `prod` + seeding are somehow enabled. `UserSeedService` never overwrites an existing login, so a restart never reverts an operator-rotated password to the demo value.

Patient demographics (names, card numbers, birth years) are served by the real MIS; episodes in `data-icu.sql` reference patients by their MIS IDs (e.g. 1001 = Петренко, 1002 = Коваленко, 1003 = Сидоренко). Tests resolve patients dynamically via the API (`tests/helpers/test-users.ts`, `tests/helpers/medication.ts`).

Prosthetics seed patients (demographics served by the real MIS; clinical fields in local tables):

| Patient | ID | Order | Template |
|---|---|---|---|
| Сніжко Іван Петрович | `900001` | ПВ-26-0413 (upper_limb) | TP-UL-01 (ACTIVE) |
| Гаврилюк Олена Миколаївна | `900002` | ПВ-26-0414 (lower_limb) | TP-LL-01 (DRAFT) |

3 seed episodes with 4 seed clinical days (3 OPEN, 1 NURSE_SIGNED) with fixed UUIDs (used in integration tests).

Prosthetics E2E isolation uses fixed seed IDs per spec (no `.first()` race).

---

Legacy MedicineList import (issues #285–#292) was cancelled by owner decision: no imported lists are needed. The one-shot `migration`-profile importer, its staging tables (`import_run/map/quarantine`, dropped by `med/006-drop-import-staging.sql`), the source CSVs and this runbook section were removed. Prescription lists are created manually by doctors («Створити листок», `PRESCRIPTION_LIST_CREATE`); vital-sign grids self-provision on first read (`VitalSignService.getOrCreate`).

---

## Project Structure

```
icu-patient-chart/
├── backend/                    ← Maven multi-module reactor (parent POM + 6 modules: common, icu-chart, medication-sheet, prosthesis-manufacturing, shift-handover, app)
│   ├── common/                 ← shared platform leaf (no internal deps): `@SpringBootApplication` main class, auth/JWT,
│   │   │                         security config, multi-DB wiring, platform controllers (auth/user/patient/admin/audit/
│   │   │                         settings/equipment-checks), `entity/base` + `entity/core` (User, Permission,
│   │   │                         RolePermission, AuditLog, ...), `repository/core`, exception handlers, MIS client,
│   │   │                         services (Auth, Audit, PermissionService/PermissionCatalog, equipment checks),
│   │   │                         Liquibase changelogs (master yamls + 61 SQL files in
│   │   │                         `db/changelog/{core (17), icu (11), med (13), prosth (20)}/`; `033` is the
│   │   │                         equipment-item identity fix)
│   ├── icu-chart/              ← ICU chart feature: `com.superhumans.icu.*` (entities + repositories) + ICU domain
│   │                             packages (controller ×13, service ×16, dto, mapper); depends on common
│   ├── medication-sheet/       ← medication sheet feature (`com.superhumans.medicationsheet.*`); depends on common
│   ├── prosthesis-manufacturing/ ← prosthetics feature (`com.superhumans.prosthesismanufacturing.*`); depends on common
│   ├── shift-handover/         ← shift handover/PPR feature; depends on common
│   └── app/                    ← deployable shell (no production code): repackages the runnable JAR (mainClass in
│                                 common); hosts the ArchUnit `ModuleBoundaryTest`
├── frontend/                   ← React 19 + TypeScript + Vite + Tailwind CSS 4 + Base UI (single app, no feature subfolder roots)
│   ├── package.json
│   ├── vite.config.ts
│   ├── tsconfig*.json
│   ├── index.html
│   └── src/
│       ├── App.tsx             # Root component + routing (Guard / LoginRoute / RoleRedirect)
│       ├── pages/              # LoginPage, AppSelectorPage, doctor/, nurse/, prescription/, prosthetics/, admin/, equipment-checks pages
│       ├── components/         # per-feature: icu/, monitoring/, prescription/, common/, prosthetics/, navigation/, ui/
│       ├── api/                # client.ts + per-feature modules (platform, icu, medication, prosthetics)
│       ├── types/              # shared DTO types: core.ts, icu.ts, medication.ts
│       ├── equipment/          # typed equipment boundary (checkSheet, inventory, report, schedule, provenance, access)
│       ├── prosthetics/        # isolated feature root (ProstheticsContext, types, validation, failureCategories)
│       ├── services/           # AuthContext
│       ├── layouts/            # Doctor, Nurse, Global layouts
│       ├── lib/ utils/         # shared helpers (clinicalRanges, errorMessage)
  │   └── test/               # Vitest tests (159 files)
├── tests/                      # Playwright E2E (118 files, 570 tests locally, 11 projects)
│   ├── playwright.config.ts    # + equipment-chromium
│   ├── equipment-off.config.ts # OFF-only verification
│   ├── pages/                  # Page objects (7)
│   ├── fixtures/               # Role-based test fixtures
│   └── specs/                  # 117 tracked specs + equipment/ and equipment-off/
├── docs/                       # Технічне завдання (3026 lines), TESTING_GUIDE
└── README.md
```

---

## Development

### Commands

#### Backend
| Command | Action |
|---|---|
| `mvn -pl app spring-boot:run` | Dev server on `:8085` |
| `mvn clean package -DskipTests` | Build JAR |
| `mvn compile` | Compile only |
| `mvn test` | Run unit tests (302 test files; 1635 tests) |
| `mvn verify` | Unit tests + JaCoCo coverage floor (0.50 instruction / 0.40 branch per module) — the CI backend-test gate |
| `mvn test -Pintegration-test` | Run integration tests (450) — requires Docker/PostgreSQL 16 |

#### Frontend
| Command | Action |
|---|---|
| `npm run dev` | Vite dev server on `:5173` |
| `npm run build` | `tsc -b && vite build` |
| `npm run lint` | Oxlint |
| `npx tsc --noEmit` | Type-check without build |
| `npm t` | Run Vitest tests (1423 across 160 files) |

#### E2E Tests (`cd tests`)
| Command | Action |
|---|---|
| `npx playwright test` | Run all E2E tests (118 files, 570 tests locally; includes untracked exploratory specs) |
| `npx playwright test --project=doctor-chromium --project=hod-chromium --workers=1` | Run only doctor + HOD tests |
| `npx playwright test --ui` | Run with Playwright UI mode |
| `npx playwright test --list` | List tests |
| `npx playwright show-report` | View HTML report |

### Development Workflow (local-first)

**Tests run locally by default; CI only on explicit user request.** The loop: local checks → implement → run the relevant suite(s) locally → fix, re-run until green → stage/commit (Conventional Commits). Push / poll / triage CI (`gh run watch`, `gh run view`, `gh run download`) only when the user explicitly asked for a CI run.

| Job | What it runs | Trigger |
|---|---|---|
| `format-check` | Checkstyle + oxlint + `tsc --noEmit` | Push to `main` / `develop` or PR to `main` |
| `backend-test` | `mvn clean test` (unit, PostgreSQL service) | Same |
| `backend-integration` | `mvn test -Pintegration-test` | Same |
| `frontend-test` | Vitest + production build | Same |
| `e2e-test` | Playwright (117 tracked specs + setup; `needs: backend-test, frontend-test`) | Same |
| `build` | JAR + frontend dist artifacts | Main push only; needs all 5 jobs |

CI jobs run in parallel when triggered; if any fails, fix and repeat until every check passes.

### Testing Summary
- **Backend tests**: 302 test files, **1635 unit tests** across the multi-module reactor — common (323 + 17 LDAP-gated skips) + icu-chart (459 + 9 skips) + medication-sheet (254) + prosthesis-manufacturing (405) + shift-handover (183 + 4 Postgres-gated skips) + app (11, ArchUnit `ModuleBoundaryTest` + `MultidbPackageStringsTest`) — `mvn verify`
- **Backend integration tests**: **450** tests on PostgreSQL 16 (common 10, med 29, prosth 84, icu 327; 15 Ldap/Postgres-gated skips) — `mvn test -Pintegration-test`
- **Frontend Vitest tests**: **1423 tests (160 files)** — includes responsive + prosthetics + shift-handover + equipment boundaries
- **E2E Playwright tests**: **118 files / 570 tests locally**, 11 projects (setup, login, doctor, nurse, hod, admin, api, prosthetics, equipment, responsive-mobile, responsive-tablet). Tracked specs: 117 + setup; the local list may include untracked exploratory files. Equipment project: **29/29** (15 setup + 14 equipment); OFF config: **1/1**.
- **Audit v2**: **171 ON / 160 OFF** actions (11 equipment); `docs/Access-Matrix.md`: **245** endpoints; core changesets: **33** (up to `033`).
- **CI**: GitHub Actions — PostgreSQL service, JDK 25, Node 22, Playwright chromium, 40min timeout

### Resolved Issues (from exploratory testing — #71-#74)
- [#71](https://github.com/volyamnyi/intensive-care-unit-patient-chart/issues/71) **RESOLVED** — Cyrillic encoding: `data-med.sql` now uses explicit `ON CONFLICT` auto-heal clause
- [#72](https://github.com/volyamnyi/intensive-care-unit-patient-chart/issues/72) **RESOLVED** — MockMIS patient name prefix cleaned
- [#73](https://github.com/volyamnyi/intensive-care-unit-patient-chart/issues/73) **RESOLVED** — Nurse detail view fixed
- [#74](https://github.com/volyamnyi/intensive-care-unit-patient-chart/issues/74) **RESOLVED** — Ghost button removed

> **Note:** All E2E tests require fresh PostgreSQL databases between full runs because seed `data-{core,icu,med,prosth}.sql` uses `ON CONFLICT (id) DO NOTHING`. CI always starts with clean DBs. For local development, run `DROP SCHEMA public CASCADE; CREATE SCHEMA public;` in each of the 4 databases before each test run.

> **Testing Guide:** See [docs/TESTING_GUIDE.md](docs/TESTING_GUIDE.md) for comprehensive testing documentation.

### Commit Conventions

[Conventional Commits](https://www.conventionalcommits.org/):
```
feat: add new feature
fix: correct a bug
refactor: restructure code
docs: update documentation
chore: maintenance tasks
```

### Role Permissions

Access is enforced by a **dynamic role-permission matrix** (36 permission codes across 5 categories in `PermissionCatalog`). The table below lists each permission (code and label) and the roles **granted it by default** via `PermissionCatalog.defaultMatrix()`. Administrators can change these grants at runtime through the admin UI («Доступи та ролі»), and the changes take effect immediately.

| Permission (code → label) | DOCTOR | NURSE | HOD | ADMIN | AUDITOR | ADJ. SPECIALIST | PROSTHETIST | PROSTH. ADMIN |
|---|---|---|---|---|---|---|---|---|
| `EPISODE_CREATE` — Створення епізоду | ✓ | — | ✓ | — | — | — | — | — |
| `CLINICAL_DAY_CREATE` — Створення клінічного дня | ✓ | — | ✓ | — | — | — | — | — |
| `SIGN_NURSE` — Підпис медсестрою | — | ✓ | — | — | — | — | — | — |
| `SIGN_DOCTOR` — Підпис лікарем | ✓ | — | ✓ | — | — | — | — | — |
| `REOPEN_DAY` — Перевідкриття дня | — | — | ✓ | — | — | — | — | — |
| `PRESCRIPTION_CREATE` — Планування призначень | ✓ | — | ✓ | — | — | — | — | — |
| `PRESCRIPTION_LIST_CREATE` — Створення листка призначень | ✓ | — | ✓ | — | — | — | — | — |
| `PRESCRIPTION_EXECUTE` — Виконання призначень | — | ✓ | — | — | — | — | — | — |
| `PRESCRIPTION_ACTUAL_TIME_EDIT` — Коригування фактичного часу виконання призначення | ✓ | — | ✓ | — | — | — | — | — |
| `VITALS_ENTER` — Введення показників | — | ✓ | — | — | — | — | — | — |
| `PATIENT_VIEW` — Перегляд даних пацієнта | ✓ | ✓ | ✓ | ✓ | — | ✓ | — | — |
| `SCALE_APACHE_SOFA` — Шкали APACHE II / SOFA | ✓ | — | ✓ | — | — | — | — | — |
| `SCALE_CAMICU_BRADEN_RASS` — Шкали CAM-ICU / Браден / RASS | ✓ | ✓ | ✓ | — | — | — | — | — |
| `AUDIT_ACCESS` — Журнал аудиту | — | — | — | ✓ | — | — | — | — |
| `AUDIT_SECURITY_ACCESS` — Журнал безпекових подій | — | — | — | — | ✓ | — | — | — |
| `AUDITOR_VIEW` — Read-only доступ аудитора | — | — | — | — | ✓ | — | — | — |
| `PROSTHETICS_DASHBOARD` — Дашборд протезування | — | — | — | — | — | — | ✓ | ✓ |
| `PROSTHETICS_INSTANCE_CREATE` — Створення процесу (Wizard) | — | — | — | — | — | — | ✓ | ✓ |
| `PROSTHETICS_STEP_COMPLETE` — Виконання кроків / файли | — | — | — | — | — | — | ✓ | ✓ |
| `PROSTHETICS_PAUSE_RESUME` — Пауза / відновлення | — | — | — | — | — | — | ✓ | ✓ |
| `PROSTHETICS_INSTANCE_DELEGATE` — Делегування власного процесу | — | — | — | — | — | — | — | — |
| `PROSTHETICS_INSTANCE_RECEIVE` — Приймання / відхилення делегування | — | — | — | — | — | — | — | — |
| `PROSTHETICS_INSTANCE_FORCE_DELEGATE` — Примусове перепризначення процесу | — | — | — | — | — | — | — | — |
| `PROSTHETICS_TEMPLATE_MANAGE` — Керування шаблонами | — | — | — | — | — | — | — | ✓ |
| `PROSTHETICS_ORDER_MANAGE` — Пацієнти та замовлення | — | — | — | — | — | — | — | ✓ |
| `MODULE_ICU_ACCESS` — Модуль: Карта інтенсивної терапії | ✓ | ✓ | ✓ | — | — | — | — | — |
| `MODULE_MEDICATION_ACCESS` — Модуль: Листок призначень | ✓ | ✓ | ✓ | — | — | — | — | — |
| `MODULE_PROSTHETICS_ACCESS` — Модуль: Виробництво протезів | — | — | — | — | — | — | ✓ | ✓ |
| `MODULE_ADMIN_ACCESS` — Модуль: Адміністрування | — | — | — | ✓ | ✓ | — | — | — |
| `MODULE_HANDOVER_ACCESS` — Модуль: Передача зміни | ✓ | — | ✓ | ✓ | — | — | — | — |
| `HANDOVER_VIEW` — Перегляд передачі зміни | ✓ | — | ✓ | ✓ | — | — | — | — |
| `HANDOVER_SUBMIT_ACCEPT` — Здача та прийняття передачі | ✓ | — | ✓ | ✓ | — | — | — | — |
| `PROSTHETICS_PRODUCTION_VIEW` — Моніторинг виробництва | — | — | ✓ | — | — | — | ✓ | ✓ |
| `PROSTHETICS_PRODUCTION_VIEW_ALL` — Виробництво всіх протезистів | — | — | ✓ | — | — | — | — | ✓ |
| `PROSTHETICS_PRODUCTION_PATIENT_VIEW` — Дані пацієнта у виробництві | — | — | — | — | — | — | — | ✓ |
| `PROSTHETICS_PRODUCTION_QUALITY_VIEW` — Якість виробництва | — | — | — | — | — | — | ✓ | ✓ |

> **Notes**
> - `HOD` = `HEAD_OF_DEPARTMENT`; `ADJ. SPECIALIST` = `ADJACENT_SPECIALIST`; `PROSTH. ADMIN` = `PROSTHETICS_ADMINISTRATOR`.
> - Module-visit permissions (`MODULE_*_ACCESS`) control navigation to a sub-app. Access to a module is `role (if clinical core or granted) OR permission` — revoking a module permission never locks a role out of its own module.
> - A role granted a `MODULE_*_ACCESS` for a clinical module enters via `/icu/doctor` or `/prescriptions/doctor` and can view it read-only; writes still require the specific operation permission.
> - A granted permission is **additive** to the role's default set — the role-permission matrix is `default-deny`, and presence of a grant row means the role holds that permission.
> - Retired catalog codes (history only; the code must not be reused): `HANDOVER_CREATE`, `HANDOVER_DEPARTMENT_MANAGE`, `HANDOVER_MEMBER_MANAGE`, `HANDOVER_HUDDLE_REPORT`. They were removed from `PermissionCatalog`/defaults and from the API by `core/020` and `core/021`; the admin matrix no longer offers them.

---

## Security

- **Authentication**: JWT is set in an **httpOnly cookie** named `jwt` on login and cleared on logout. The same token is also returned in the login JSON body for supported non-browser Bearer API clients; browser UI auth uses the cookie and never stores the token in `localStorage` (only the lightweight `auth:session` flag is stored). The cookie is `SameSite=Lax`; sibling subdomains are same-site, so only trusted sibling origins may host content that can initiate requests to this app. If an untrusted sibling origin is introduced, add and verify a CSRF defense or change the cookie policy before deployment. The Axios client is configured with `withCredentials: true`, and the JWT filter accepts a `Bearer` Authorization header. The same `POST /api/auth/login` endpoint serves both local (BCrypt) and directory (Active Directory/LDAP bind) authentication: existing local accounts verify passwords locally, LDAP-bound accounts bind on every login, and a first-time directory user is provisioned locally as a permissionless `GUEST` (see AGENTS.md Active Directory Safety Directive).
- **Password Storage**: BCrypt hashing (local accounts only — directory passwords are verified by bind and never stored; LDAP rows keep a NULL `password_hash`)
- **Authorization**: Spring Security **method + URL-based** enforcement, layered on a **dynamic permission matrix** — precise rules are `@PreAuthorize("@permissionService.has('CODE')")` (so admin edits to role permissions take effect immediately), module-visit gates via `MODULE_*_ACCESS`, and URL ceilings in `ClinicalSecurityRules`
- **Active Directory (LDAP/LDAPS, read-only bind)**: the directory is used exclusively for authentication, user search, and profile reads — no user/group/attribute/membership writes exist anywhere. First-time directory users become `GUEST` (zero permissions, outside all URL ceilings); roles are assigned locally only. Configuration is environment-only (`APP_LDAP_ENABLED`, `APP_LDAP_URLS`, `APP_LDAP_BASE`, `APP_LDAP_USERNAME`, `APP_LDAP_PASSWORD`, no defaults; TLS via the JVM truststore) and applies to **local/prod only — CI maps zero LDAP secrets** (`APP_LDAP_ENABLED=false` in all test jobs). LDAP test suites run exclusively locally (corporate AD is unreachable from CI, where they report SKIPPED)
- **MIS API (single-mode)**: `POST {app.mis.api.base-url}{app.mis.api.run-path}` with static integration login; environment-only credentials for the real MIS (`APP_MIS_API_BASE_URL`, `APP_MIS_API_LOGIN`, `APP_MIS_API_PASSWORD`, `APP_MIS_API_INSTALLATION_GUID`, no defaults; path overrides via `APP_MIS_API_RUN_PATH`) apply to **local/prod only — CI points the same client at the sidecar stub** (`tests/mis-stub/`, `127.0.0.1:9099` with `e2e-stub` credentials) and maps zero MIS secrets. The MIS Data Policy (strictly read-only, no exceptions — PDF transfer banned, Phase 16, #269) applies.
- **CORS**: exact origin allowlist (`app.cors.allowed-origins` / `APP_CORS_ALLOWED_ORIGINS`, test-pinned; a `*` origin must never combine with credentials); the **WebSocket** endpoint (`WebSocketConfig`) is restricted to `http://localhost:5173` and `http://localhost:3000`
- **CSRF**: no CSRF tokens — the defense is the `SameSite=Lax` cookie plus safe-method discipline (stateless API)
- **API docs**: `/v3/api-docs` + Swagger UI are disabled by default (`springdoc.api-docs.enabled=false`; enabled only under the `dev` profile) and doubly blocked in prod (yml + nginx 404); `/actuator/**` requires `ADMINISTRATOR`/`AUDITOR`
- **Audit**: **Audit v2** is the canonical journal — module services append typed events to a transactional outbox (same DB transaction as the business fact), a shared relay delivers them at-least-once into `audit_events`, and retention/archive plus coverage gates run in the build. The legacy `AuditService`/`audit_logs` dual-write remains available for cutover (`app.audit.legacy-write-enabled`, default `true`); significant reads are audited at the controller boundary and the admin console searches `GET /api/audit/events` (module filter includes `handover`)
- **Optimistic Locking**: `@Version` field on all `BaseEntity` subclasses prevents concurrent overwrites

---

## License

MIT License. See [LICENSE](LICENSE).
