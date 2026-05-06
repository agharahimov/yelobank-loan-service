# DECISIONS.MD
## YeloBank Loan Service - Decision Log

## Phase 1 Infrastructure - Implementation Record
Date: 2026-05-06
Scope: Document what was implemented for Phase 1, what differs from `MASTER_PLAN.md`, and why.

---

## 1) What Was Completed

### 1.1 Root Infrastructure Stack (`docker-compose.yml`)
Created root file:
- `docker-compose.yml`

Implemented services from Section 6 of `MASTER_PLAN.md`:
- PostgreSQL 16 (`postgres:16-alpine`) on `5432`
- Redis 7 (`redis:7-alpine`) on `6379`
- Apache Kafka in KRaft mode (`apache/kafka:3.8.1`) on `9092`
- Prometheus (`prom/prometheus:v2.54.1`) on `9090`
- Grafana (`grafana/grafana-oss:11.1.0`) on `3000`
- Loki (`grafana/loki:3.1.0`) on `3100`
- Promtail (`grafana/promtail:3.1.0`)

Also implemented:
- Common network: `yelobank-net`
- Named persistent volumes for all stateful components
- Health checks for all services
- Restart policy: `unless-stopped`
- Kafka KRaft bootstrap configuration
- Grafana dependency on Prometheus and Loki
- Promtail dependency on Loki

### 1.2 Monitoring Configuration Files
Added required config files referenced by Compose mounts:
- `monitoring/prometheus.yml`
- `monitoring/loki-config.yml`
- `monitoring/promtail-config.yml`
- `monitoring/grafana/provisioning/datasources/datasource.yml`

Reason: without these files, `docker compose up` would fail due to missing mount targets.

### 1.3 Flyway Migrations (7 Files)
Created under planned path:
- `services/loan-processing/src/main/resources/db/migration/V1__create_customers.sql`
- `services/loan-processing/src/main/resources/db/migration/V2__create_loans.sql`
- `services/loan-processing/src/main/resources/db/migration/V3__create_loan_offers.sql`
- `services/loan-processing/src/main/resources/db/migration/V4__create_kyc_verifications.sql`
- `services/loan-processing/src/main/resources/db/migration/V5__create_repayment_schedule.sql`
- `services/loan-processing/src/main/resources/db/migration/V6__create_outbox_events.sql`
- `services/loan-processing/src/main/resources/db/migration/V7__create_audit_logs.sql`

Schema implemented according to Section 8:
- UUID primary keys
- Timestamp fields
- FK relationships across loan flow tables
- Status fields as `VARCHAR` (aligned with plan wording)
- Outbox payload as `JSONB`
- Optimistic locking column: `version INTEGER` on `loans`

Additional practical DB details added:
- `CREATE EXTENSION IF NOT EXISTS pgcrypto;` in V1 for UUID generation
- `DEFAULT gen_random_uuid()` for UUID PKs
- `DEFAULT NOW()` for common timestamp columns
- Operational indexes on FK/status/correlation/outbox lookup columns

### 1.4 Validation Performed
Executed and passed:
- `docker compose config`

Outcome:
- Compose YAML is syntactically valid and resolves correctly.

---

## 2) Changes vs `MASTER_PLAN.md`

### 2.1 Repository Structure Reality vs Planned Multi-Module
Planned in `MASTER_PLAN.md`:
- Full Gradle multi-module with `services/*` modules declared in `settings.gradle.kts`

Current repo state:
- Root project is still single-module (`settings.gradle.kts` only defines root project)
- Migrations were created in future target location (`services/loan-processing/...`) to match long-term architecture

Decision:
- Prepare migration files at their future canonical path now, even before full module wiring.

Impact:
- Positive: migration scripts are ready and organized per target architecture.
- Gap: current running root app does not automatically consume migrations from `services/loan-processing/...` until module setup is completed.

### 2.2 Compose Scope
Planned folder map in `MASTER_PLAN.md` includes a larger set of app services eventually.

Current decision:
- Compose currently includes infrastructure stack only (DB, cache, messaging, monitoring).

Reason:
- Phase 1 checklist explicitly focuses on infrastructure and migrations first.

### 2.3 Prometheus Targets
Initial consideration was to scrape infra service ports directly.
Final decision:
- Keep Prometheus config minimal and valid for current stage (Prometheus and Loki jobs), with note for adding service actuator endpoints later.

Reason:
- Raw ports like PostgreSQL/Redis/Kafka are not native Prometheus metrics endpoints without exporters.

### 2.4 Loan Offer Uniqueness Constraint
Planned schema table in Section 8 does not explicitly require unique `loan_id` in `loan_offers`.
Final migration decision:
- `loan_id` kept as FK without extra unique constraint.

Reason:
- Stay strictly close to provided schema contract and avoid adding behavioral constraints not explicitly specified yet.

### 2.5 Kafka / ZooKeeper Image Viability and Replacement Strategy
Problem summary:
- The original Docker Compose stack referenced `bitnami/zookeeper:*` and `bitnami/kafka:*`.
- Those Bitnami Docker Hub images are no longer a safe dependency for this project because they are being moved to a commercial Secure Images registry and may produce `manifest unknown` or pull failures.
- This blocks local development and makes the messaging layer fragile.

Chosen solution:
- Migrate Kafka to **KRaft mode**.
- Remove ZooKeeper entirely.
- Replace the current Kafka image with a maintained KRaft-capable Kafka image such as `apache/kafka`.

Why this was chosen:
- KRaft is the modern Kafka deployment model and avoids the legacy ZooKeeper dependency.
- It removes a failing external dependency while keeping the architecture aligned with the event-driven design in `MASTER_PLAN.md`.
- It is the most future-proof option and minimizes operational complexity for local development and eventual deployment.

What must change in the system:
- Remove the `zookeeper` service from `docker-compose.yml`.
- Remove the `zookeeper_data` volume.
- Replace Kafka startup configuration from ZooKeeper-based settings to KRaft settings.
- Replace Bitnami-specific environment variables such as `KAFKA_CFG_ZOOKEEPER_CONNECT` and `ALLOW_PLAINTEXT_LISTENER`.
- Configure Kafka with KRaft variables such as `KAFKA_CLUSTER_ID`, `KAFKA_NODE_ID`, `KAFKA_PROCESS_ROLES`, `KAFKA_CONTROLLER_QUORUM_VOTERS`, `KAFKA_CONTROLLER_LISTENER_NAMES`, `KAFKA_LISTENERS`, and `KAFKA_ADVERTISED_LISTENERS`.
- Keep the service name `kafka` to minimize downstream changes in clients and configs.
- Use internal listener `kafka:9092` for containers and `localhost:9092` for host access.
- Update the Kafka healthcheck to match the new image and startup mode.
- Update any documentation or environment notes that still mention ZooKeeper-based Kafka.

---

## 3) ARM64 (Mac M3 Pro) Compatibility Decisions

Decisions taken:
- Selected widely used multi-arch images (`postgres`, `redis`, `apache/kafka`, `grafana/*`, `prom/*`) with ARM support.
- The Kafka replacement is an ARM64-compatible, actively maintained image so the stack stays usable on a Mac M3 Pro.
- Did not hard-pin `platform:` to avoid forcing emulation when native ARM images are available.

Tradeoff:
- Better native performance on Apple Silicon.
- If the chosen Kafka image later lacks ARM manifest, add per-service `platform: linux/arm64` (preferred) or fallback to amd64 emulation only for that service.

---

## 4) Risks / Gaps Remaining After This Phase

1. Flyway execution path mismatch risk:
   - Root Spring Boot app currently uses `src/main/resources`.
   - New migrations are in `services/loan-processing/...` and are not automatically wired in root runtime yet.

2. Runtime verification not yet completed end-to-end:
   - Compose syntax validated, but full `docker compose up` health stabilization and service checks are still pending as a documented checklist step.

3. Monitoring depth intentionally minimal in Phase 1:
   - Prometheus exporters for PostgreSQL/Redis/Kafka are not included yet.
   - This is acceptable for bootstrap but should be expanded in observability phase.

4. Local Docker Desktop path assumptions for Promtail:
   - Promtail config mounts Docker log paths (`/var/lib/docker/containers`) that depend on Docker Desktop behavior on macOS.

5. Kafka migration compatibility risk:
   - Moving from ZooKeeper-based Kafka to KRaft changes broker startup, listener wiring, and health checks.
   - Any future Spring Kafka clients should continue using the same logical bootstrap host (`kafka:9092` inside Compose) to reduce application churn.

---

## 5) Phase 1 Checklist Status (Based on Current Repo)

From `MASTER_PLAN.md` Phase 1:

- [x] `docker-compose.yml` with all required infrastructure services
- [x] Flyway migrations (all 7 tables)
- [ ] Verify all containers start cleanly (syntax verified; full runtime verification pending)
- [ ] DataGrip connected to PostgreSQL (not validated yet)

---

## 6) Immediate Next Actions (Recommended)

1. Run stack and verify health endpoints/logs:
   - `docker compose up -d`
   - Validate all containers are healthy.

2. Align Gradle project with planned multi-module architecture:
   - Add `services:loan-processing` to `settings.gradle.kts`
   - Add module `build.gradle.kts`
   - Configure Flyway locations for module runtime

3. Confirm migrations execute against PostgreSQL 16:
   - Run app/module startup with Flyway enabled
   - Check Flyway schema history table

4. Complete Phase 1 closure evidence:
   - Screenshot/container status for report
   - DataGrip connection proof

---

## 7) Decision Summary

Phase 1 implementation is functionally prepared and aligned with the project direction in `MASTER_PLAN.md`. The largest intentional divergence is sequencing: infrastructure assets and migrations were created ahead of full multi-module wiring. This reduces startup risk and accelerates Phase 2, but module alignment and end-to-end runtime verification are still required to mark Phase 1 fully complete.

