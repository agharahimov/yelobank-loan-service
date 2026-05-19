# MASTER_PLAN.md
# YeloBank Loan Processing Backend System
# Internship Project — UFAZ Computer Science
# Title: "Development and Testing of a Loan Processing Backend System Using Reactive REST APIs"

---

## 1. PROJECT CONTEXT

This is a reactive, production-grade loan processing backend built during a software engineering
internship at YeloBank (Azerbaijan). The system is designed following patterns and standards used
in real banking environments.

The report will be written as participation in the bank's actual system — explaining architecture
decisions, patterns, and tradeoffs at a professional level.

- **Report deadline:** 1 month from project start
- **Defense:** Yes, verbal defense required
- **Code submission:** Not required (report only)
- **Language:** Java 17
- **Build tool:** Gradle with Kotlin DSL (build.gradle.kts) — used by YeloBank
- **IDE:** IntelliJ IDEA + GitHub Copilot

---

## 2. BUILD TOOL & JAVA VERSION

### Why Gradle (not Maven)
- YeloBank engineering teams use Gradle
- Faster incremental builds than Maven
- Kotlin DSL (build.gradle.kts) is type-safe and modern
- Better multi-module project support
- Industry standard for modern Java/Spring projects

### Why Java 17
- Stable LTS (Long Term Support) release for the current development environment
- Minimum requirement for Spring Boot 3.x is Java 17
- All libraries used are fully compatible: WebFlux, R2DBC, Resilience4j, Kafka, Testcontainers
- Java 21 remains the production target and introduces Virtual Threads (Project Loom) — worth mentioning in report as context
  for why reactive programming matters even more now

### Project creation in IntelliJ
- New Project → Spring Initializr
- Language: Java
- Build system: Gradle - Kotlin
- Java version: 17
- Group: az.yelobank
- Artifact: loan-processing
- Packaging: Jar

---

## 3. BUSINESS FLOW (What the system does)

A customer applies for a loan. The system processes it end-to-end through these stages:

```
STAGE 1 — APPLICATION
Customer submits loan application via REST API.
Idempotency key checked in Redis (prevent duplicates).
Application saved with status: PENDING.
Event published: LoanApplicationReceived

STAGE 2 — CREDIT SCORING
Credit Scoring Service consumes event.
Calls Mock Credit Bureau (WebClient + Circuit Breaker).
Returns credit score (300-850).
Updates status: SCORED.
Event published: LoanScoringCompleted

STAGE 3 — OFFER GENERATION
Underwriting logic calculates:
  - Interest rate (based on score + loan amount + term)
  - Maximum approved amount
  - Repayment term options
Offer saved to database.
Status: OFFER_GENERATED
Customer notified (Kafka event -> Notification Service).
Event published: LoanOfferGenerated

STAGE 4 — CUSTOMER ACCEPTS OFFER
Customer reviews offer via GET /loans/{id}/offer
Customer accepts via POST /loans/{id}/offer/accept
Status: OFFER_ACCEPTED

STAGE 5 — KYC / BIOMETRIC VERIFICATION
System calls Mock KYC Service (simulates SIMA KYC Biometric).
Customer uploads: selfie photo + document photo (front/back).
KYC Service compares faces and extracts document data.
  IF match_score >= 0.85:
    Status: KYC_PASSED
    Proceed to document signing
  IF match_score < 0.85:
    Status: KYC_FAILED
    Trigger: CustomerCallRequired event
    Loan Officer must manually review
    Status: PENDING_MANUAL_REVIEW

STAGE 6 — DOCUMENT SIGNING (E-Signature)
Customer receives signing request (mock e-signature service).
Customer signs loan agreement document.
Signed document stored (mock document storage).
Status: DOCUMENTS_SIGNED
Event published: LoanDocumentsSigned

STAGE 7 — FINAL APPROVAL
Automated final check after documents signed.
Pessimistic lock on loan record during approval.
Status: APPROVED
Outbox table entry written.
Outbox relay publishes: LoanApproved to Kafka.

STAGE 8 — DISBURSEMENT
Disbursement Service consumes LoanApproved.
Calls Mock Core Banking Service (CBS) via WebClient.
Circuit Breaker + Retry wraps CBS call.
  IF disbursement SUCCESS:
    Status: DISBURSED
    Event: LoanDisbursed
  IF disbursement FAILS:
    Compensating Transaction executed:
      - Status reverted to APPROVED (for retry)
      - Alert sent to operations team
      - Retry with exponential backoff

STAGE 9 — REPAYMENT SCHEDULE
Consumes LoanDisbursed event.
Calculates monthly installments (reducing balance method).
Inserts rows into repayment_schedule table.
Status: ACTIVE
```

---

## 4. AUTHENTICATION & SECURITY

**Strategy:** JWT (JSON Web Tokens) with Spring Security WebFlux

**Flow:**
1. Customer registers -> POST /auth/register
2. Customer logs in -> POST /auth/login -> returns:
    - access_token (expires: 15 minutes)
    - refresh_token (expires: 7 days, stored in Redis)
3. Every protected request sends: Authorization: Bearer {token}
4. Spring Cloud Gateway validates JWT before routing
5. Refresh -> POST /auth/refresh -> new access_token

**Roles:**
- CUSTOMER — can apply, view own loans, accept offers, upload KYC
- LOAN_OFFICER — can view flagged loans, manually approve KYC failures
- ADMIN — full access

**Token type:** HS256 (HMAC SHA-256 with secret key)
**Secret storage:** Environment variable (never hardcoded)
**Security headers:** Configured in Gateway (CORS, XSS protection)

---

## 5. KYC / BIOMETRIC — DESIGN DECISION

**Real system:** SIMA KYC Biometric (State Information Management Agency of Azerbaijan).
Banks in Azerbaijan use this for identity verification. Requires government approval and
production API credentials — not available for development/internship projects.

**Our approach:** Mock KYC Service — a separate Spring WebFlux microservice that simulates
SIMA's API contract.

**What the mock does:**
- Accepts multipart upload: selfie image + document image
- Simulates face comparison using configurable score (via env var)
- Returns structured response matching what SIMA would return:

```json
{
  "match_score": 0.91,
  "verification_status": "VERIFIED",
  "extracted_data": {
    "full_name": "...",
    "fin_code": "...",
    "date_of_birth": "...",
    "document_expiry": "..."
  }
}
```

- Test scenarios configurable: PASS / FAIL / TIMEOUT / ERROR

> **📝 Update (Post-Implementation):** Deterministic FIN-prefix logic (33=fail, 77=pass) was not fully implemented. The mock KYC service instead uses scenario-based testing via `MOCK_KYC_SCENARIO` env var (PASS/FAIL/TIMEOUT/ERROR). Credit Bureau uses `MOCK_FAIL_RATE` for configurable failure rates instead of FIN-prefix logic. This provides more flexible testing scenarios at the cost of deterministic FIN-based outcomes.

**In the report:** Dedicated section explaining SIMA KYC, how real integration works,
why mock was used, and how the interface is designed so real SIMA can replace the mock
by changing one environment variable (URL). This is professional — real banks test against
mock KYC services before receiving production credentials.

---

## 6. FULL TECHNOLOGY STACK

### Application Services (all Java 17, Spring Boot 3.x, Gradle Kotlin DSL)

| Service              | Technology                      | Port |
|---|---|---|
| API Gateway          | Spring Cloud Gateway (WebFlux)  | 8080 |
| Loan Processing      | Spring WebFlux + R2DBC          | 8081 |
| Mock Credit Bureau   | Spring WebFlux                  | 8082 |
| Mock Core Banking    | Spring WebFlux                  | 8083 |
| Mock KYC Service     | Spring WebFlux + Multipart      | 8084 |
| Mock Notification    | Spring WebFlux                  | 8085 |

### Infrastructure (all Docker)

| Technology     | Purpose                                        | Port |
|---|---|---|
| PostgreSQL 16  | Primary database                               | 5432 |
| Redis 7        | JWT refresh tokens, idempotency, rate limiting | 6379 |
| Apache Kafka   | Event streaming (Saga, Outbox relay)           | 9092 |
| Zookeeper      | Kafka coordination                             | 2181 |
| Prometheus     | Metrics scraping                               | 9090 |
| Grafana        | Metrics dashboards                             | 3000 |
| Loki           | Log aggregation                                | 3100 |
| Promtail       | Log shipping to Loki                           | —    |

### Java Libraries

| Library                        | Purpose                              |
|---|---|
| Spring WebFlux                 | Reactive REST framework              |
| R2DBC PostgreSQL               | Reactive database driver             |
| Spring Data R2DBC              | Repository abstraction               |
| Spring Security WebFlux        | Security filter chain                |
| jjwt                           | JWT creation and validation          |
| Reactor Kafka                  | Reactive Kafka producer/consumer     |
| Resilience4j WebFlux           | Circuit Breaker, Retry, Rate Limiter |
| Flyway                         | Database migration management        |
| Lombok                         | Boilerplate reduction                |
| MapStruct                      | DTO <-> Entity mapping               |
| Springdoc OpenAPI WebFlux      | Swagger UI + API docs                |
| Spring Boot Actuator           | Health checks + Prometheus metrics   |
| Testcontainers                 | Real PostgreSQL/Redis in tests       |
| JUnit 5 + Mockito              | Unit testing                         |
| StepVerifier                   | Reactive stream testing              |
| WebTestClient                  | Integration API testing              |

---

## 7. ARCHITECTURE PATTERNS IMPLEMENTED

| Pattern                  | Where                          | Why                                          |
|--------------------------|---|----------------------------------------------|
| Hexagonal Architecture   | Loan Processing Service        | Separation of domain from infrastructure     |
| SAGA (Orchestration)     | Full loan flow                 | Manages distributed transaction (9 stages)   |
| Outbox Pattern           | Approval -> Kafka              | Guarantees event delivery even if Kafka down |
| Idempotency              | Loan application submission    | Prevents duplicate loans from double-clicks  |
| Circuit Breaker          | Credit Bureau + CBS + KYC      | Handles external service failures gracefully |
| Retry + Backoff          | Same as above                  | Transient failure recovery                   |
| Optimistic Locking       | Offer acceptance stage         | Prevents two concurrent acceptances          |
| Pessimistic Locking      | Final approval stage           | Ensures single approval execution            |
| Rate Limiting            | API Gateway (Redis)            | Prevents API abuse                           |
| Compensating Transaction | Disbursement failure           | Rollback when CBS call fails                 |
| Correlation ID           | All services, all logs         | Full request traceability                    |
| DTO Pattern              | All API layers                 | Never expose domain entities directly        |
| Global Exception Handler | All services                   | Consistent error response format             |
| Repository Pattern       | Database layer                 | Abstracts R2DBC from application logic       |
| Factory Pattern          | Offer calculation              | Encapsulates interest rate logic             |
| Time Limiter             | Credit Bureau + CBS + KYC      | Prevents hanging external calls              |

> **📝 Update (Post-Implementation):** The implementation uses a pragmatic hybrid of Clean Architecture and Hexagonal. The domain layer is pure (zero Spring imports), application services use ports for business operations, but cross-cutting concerns (audit, auth) directly access infrastructure repositories for simplicity. Infrastructure DTOs are imported into port interfaces as a trade-off to reduce boilerplate. This deviation is documented in DECISIONS.md.

> **📝 Update (Post-Implementation):** Retry is implemented using Reactor's `Retry.backoff()` with exponential backoff (2x multiplier) for all external calls: Credit Bureau (3 attempts, 500ms initial), Core Banking (3 attempts, 1000ms initial), and KYC (3 attempts, 500ms initial). Retry happens BEFORE circuit breaker to handle transient failures. Core Banking includes idempotency key validation for safe retry of POST /disburse.

---

## 8. DATABASE SCHEMA (PostgreSQL)

```sql
-- customers
id              UUID PRIMARY KEY
full_name       VARCHAR
fin_code        VARCHAR UNIQUE        -- Azerbaijani national ID
email           VARCHAR UNIQUE
phone           VARCHAR
created_at      TIMESTAMP
password_hash   VARCHAR
role            VARCHAR   -- CUSTOMER, LOAN_OFFICER, ADMIN

-- loans
id              UUID PRIMARY KEY
customer_id     UUID FK -> customers
amount          DECIMAL(15,2)
term_months     INTEGER
purpose         VARCHAR
status          VARCHAR               -- enum: see LoanStatus.java
credit_score    INTEGER
interest_rate   DECIMAL(5,2)
version         INTEGER               -- optimistic locking field
correlation_id  UUID
created_at      TIMESTAMP
updated_at      TIMESTAMP

-- loan_offers
id              UUID PRIMARY KEY
loan_id         UUID FK -> loans
offered_amount  DECIMAL(15,2)
interest_rate   DECIMAL(5,2)
term_months     INTEGER
monthly_payment DECIMAL(15,2)
total_payable   DECIMAL(15,2)
expires_at      TIMESTAMP
accepted_at     TIMESTAMP

-- kyc_verifications
id                      UUID PRIMARY KEY
loan_id                 UUID FK -> loans
customer_id             UUID FK -> customers
match_score             DECIMAL(4,3)
verification_status     VARCHAR
extracted_fin           VARCHAR
verified_at             TIMESTAMP
manual_review_required  BOOLEAN

-- repayment_schedule
id                  UUID PRIMARY KEY
loan_id             UUID FK -> loans
installment_number  INTEGER
due_date            DATE
principal_amount    DECIMAL(15,2)
interest_amount     DECIMAL(15,2)
total_amount        DECIMAL(15,2)
status              VARCHAR           -- PENDING / PAID / OVERDUE

-- outbox_events
id              UUID PRIMARY KEY
aggregate_id    UUID
event_type      VARCHAR
payload         JSONB
created_at      TIMESTAMP
published_at    TIMESTAMP            -- NULL until published to Kafka

-- audit_logs
id                UUID PRIMARY KEY
loan_id           UUID FK -> loans
previous_status   VARCHAR
new_status        VARCHAR
changed_by        VARCHAR
correlation_id    UUID
timestamp         TIMESTAMP
notes             TEXT
```

---

## 9. API ENDPOINTS (Contract)

### Auth
```
POST   /auth/register
POST   /auth/login
POST   /auth/refresh
POST   /auth/logout
```

### Loans (CUSTOMER role)
```
POST   /api/v1/loans                      -- Submit application
GET    /api/v1/loans                      -- List own loans
GET    /api/v1/loans/{id}                 -- Get loan details
GET    /api/v1/loans/{id}/status          -- Get current status + history
GET    /api/v1/loans/{id}/offer           -- View generated offer
POST   /api/v1/loans/{id}/offer/accept    -- Accept offer
POST   /api/v1/loans/{id}/kyc             -- Upload KYC documents (multipart)
GET    /api/v1/loans/{id}/schedule        -- View repayment schedule
```

### Admin / Loan Officer
```
GET    /api/v1/admin/loans                -- All loans with filters
GET    /api/v1/admin/loans/pending-review -- KYC failures awaiting manual review
PUT    /api/v1/admin/loans/{id}/review    -- Manual KYC decision
GET    /api/v1/admin/loans/{id}/audit     -- Full audit trail
```

### Actuator (internal monitoring)
```
GET    /actuator/health
GET    /actuator/prometheus
```

---

## 10. PROJECT FOLDER STRUCTURE

This is a Gradle multi-module project. Open the ROOT folder in IntelliJ, not a subfolder.

```
yelobank-loan-service/                        <- ROOT: open this in IntelliJ
|
|-- settings.gradle.kts                       <- Declares all submodules
|-- build.gradle.kts                          <- Root build: shared plugins + versions
|-- gradle/
|   +-- wrapper/
|       |-- gradle-wrapper.jar
|       +-- gradle-wrapper.properties         <- Gradle version pinned here
|-- gradlew                                   <- Run gradle on Mac/Linux
|-- gradlew.bat                               <- Run gradle on Windows
|
|-- docker-compose.yml                        <- Starts ALL infrastructure + services
|-- MASTER_PLAN.md                            <- THIS FILE (paste at start of every AI session)
|-- DECISIONS.md                              <- Why decisions were made
|-- DASHBOARD_FIX_GUIDE.md                    <- Grafana dashboard troubleshooting
|-- GATEWAY_SECURITY_FIX.md                  <- Gateway JWT filter issues
|-- HELP.md                                   <- Quick reference guide
|-- OBSERVABILITY_GUIDE.md                    <- Metrics & logging setup
|-- TESTING_GUIDE.md                          <- Test configuration and running
|-- build-all.sh                              <- Build all services script
|
|-- services/
|   |
|   |-- api-gateway/                          <- Spring Cloud Gateway
|   |   |-- build.gradle.kts
|   |   +-- src/main/
|   |       |-- java/az/yelobank/gateway/
|   |       |   |-- GatewayApplication.java
|   |       |   |-- filter/
|   |       |   |   +-- JwtAuthGatewayFilter.java
|   |       |   |   +-- CorrelationIdGatewayFilter.java
|   |       |   +-- config/
|   |       |       |-- GatewayRoutingConfig.java
|   |       |       |-- RateLimiterConfig.java
|   |       |       +-- SecurityConfig.java
|   |       +-- resources/
|   |   +-- Dockerfile
|   |           +-- application.yml           <- Routes, rate limiter, Redis config
|   |   +-- src/test/
|   |       +-- java/az/yelobank/gateway/test/
|   |           |-- reactive/
|   |           |   +-- GatewayReactiveFlowTest.java
|   |           +-- unit/
|   |               +-- GatewayUtilsTest.java
|   |   +-- Dockerfile
|   |
|   |-- loan-processing/                      <- MAIN SERVICE (Hexagonal Architecture)
|   |   |-- build.gradle.kts
|   |   +-- src/
|   |       |-- main/
|   |       |   |-- java/az/yelobank/loan/
|   |       |   |   |-- LoanProcessingApplication.java
|   |       |   |   |
|   |       |   |   |-- domain/               <- Pure Java. ZERO Spring/framework imports.
|   |       |   |   |   |-- model/
|   |       |   |   |   |   |-- Loan.java
|   |       |   |   |   |   |-- LoanOffer.java
|   |       |   |   |   |-- enums/
|   |       |   |   |   |   +-- LoanStatus.java
|   |       |   |   |   |       Values: PENDING, SCORED, OFFER_GENERATED,
|   |       |   |   |   |               OFFER_ACCEPTED, KYC_PASSED, KYC_FAILED,
|   |       |   |   |   |               PENDING_MANUAL_REVIEW, DOCUMENTS_SIGNED,
|   |       |   |   |   |               APPROVED, DISBURSED, ACTIVE, REJECTED
|   |       |   |   |   +-- exception/
|   |       |   |   |       |-- LoanNotFoundException.java
|   |       |   |   |       |-- DuplicateApplicationException.java
|   |       |   |   |       |-- InvalidLoanStateException.java
|   |       |   |   |       |-- CoreBankingException.java
|   |       |   |   |       +-- KycServiceUnavailableException.java
|   |       |   |   |
|   |       |   |   |-- application/          <- Use cases. Orchestrates domain.
|   |       |   |   |   |-- port/
|   |       |   |   |   |   |-- in/           <- Interfaces your API calls (inbound ports)
|   |       |   |   |   |   |   |-- SubmitLoanApplicationUseCase.java
|   |       |   |   |   |   |   |-- AcceptOfferUseCase.java
|   |       |   |   |   |   |   |-- ProcessKycUseCase.java
|   |       |   |   |   |   |   +-- GetLoanStatusUseCase.java
|   |       |   |   |   |   +-- out/          <- Interfaces infrastructure must implement
|   |       |   |   |   |       |-- LoanRepositoryPort.java
|   |       |   |   |   |       |-- CustomerRepositoryPort.java
|   |       |   |   |   |       |-- CreditBureauPort.java
|   |       |   |   |   |       |-- KycServicePort.java
|   |       |   |   |   |       |-- CoreBankingPort.java
|   |       |   |   |   |       |-- EventPublisherPort.java
|   |       |   |   |   |       |-- IdempotencyPort.java
|   |       |   |   |   |       |-- LoanOfferRepositoryPort.java
|   |       |   |   |   |       |-- MetricsPort.java
|   |       |   |   |   |       |-- NotificationPort.java
|   |       |   |   |   |       +-- RefreshTokenPort.java
|   |       |   |   |   +-- service/
|   |       |   |   |       |-- LoanApplicationService.java
|   |       |   |   |       |-- CreditScoringService.java
|   |       |   |   |       |-- OfferGenerationService.java
|   |       |   |   |       |-- KycOrchestrationService.java
|   |       |   |   |       |-- DisbursementService.java
|   |       |   |   |       |-- FinalApprovalService.java
|   |       |   |   |       +-- RepaymentScheduleService.java
|   |       |   |   |
|   |       |   |   |-- infrastructure/       <- All external concerns live here
|   |       |   |   |   |-- web/
|   |       |   |   |   |   |-- controller/
|   |       |   |   |   |   |   |-- LoanController.java
|   |       |   |   |   |   |   |-- AuthController.java
|   |       |   |   |   |   |   +-- AdminController.java
|   |       |   |   |   |   |-- dto/
|   |       |   |   |   |   |   |-- request/
|   |       |   |   |   |   |   |   |-- LoanApplicationRequest.java
|   |       |   |   |   |   |   |   |-- LoginRequest.java
|   |       |   |   |   |   |   |   +-- OfferAcceptRequest.java
|   |       |   |   |   |   |   |   |   |-- ManualReviewRequest.java
|   |       |   |   |   |   |   |   |   +-- RefreshRequest.java
|   |       |   |   |   |   |   +-- response/
|   |       |   |   |   |   |       |-- LoanResponse.java
|   |       |   |   |   |   |       |-- LoanStatusResponse.java
|   |       |   |   |   |   |       |-- LoanOfferResponse.java
|   |       |   |   |   |   |   |       |-- CreditScoreResponse.java
|   |       |   |   |   |   |   |       |-- RegisterResponse.java
|   |       |   |   |   |   |       |-- AuthResponse.java
|   |       |   |   |   |   |       +-- ErrorResponse.java
|   |       |   |   |   |   +-- handler/
|   |       |   |   |   |       +-- GlobalExceptionHandler.java
|   |       |   |   |   |   +-- CorrelationIdFilter.java
|   |       |   |   |   |-- persistence/
|   |       |   |   |   |   |-- entity/
|   |       |   |   |   |   |   |-- LoanEntity.java         <- has @Version for optimistic lock
|   |       |   |   |   |   |   |-- CustomerEntity.java
|   |       |   |   |   |   |   |-- LoanOfferEntity.java
|   |       |   |   |   |   |   |-- OutboxEventEntity.java
|   |       |   |   |   |   |   |-- AuditLogEntity.java
|   |       |   |   |   |   |   |-- KycVerificationEntity.java
|   |       |   |   |   |   |   +-- RepaymentScheduleEntity.java
|   |       |   |   |   |   |-- repository/
|   |       |   |   |   |   |   |-- LoanR2dbcRepository.java
|   |       |   |   |   |   |   |-- CustomerR2dbcRepository.java
|   |       |   |   |   |   |   |-- OutboxR2dbcRepository.java
|   |       |   |   |   |   |   |-- AuditLogR2dbcRepository.java
|   |       |   |   |   |   |   |-- KycVerificationR2dbcRepository.java
|   |       |   |   |   |   |-- LoanOfferR2dbcRepository.java
|   |       |   |   |   |   +-- RepaymentScheduleR2dbcRepository.java
|   |       |   |   |   |   +-- adapter/
|   |       |   |   |   |       |-- LoanRepositoryAdapter.java   <- implements LoanRepositoryPort
|   |       |   |   |   |       |-- CustomerRepositoryAdapter.java
|   |       |   |   |   |       |-- LoanOfferRepositoryAdapter.java
|   |       |   |   |   |       |-- LoanMapper.java
|   |       |   |   |   |       +-- LoanOfferMapper.java
|   |       |   |   |   |-- messaging/
|   |       |   |   |   |   |-- KafkaEventPublisher.java         <- implements EventPublisherPort
|   |       |   |   |   |   |-- OutboxRelayScheduler.java        <- polls outbox, publishes Kafka
|   |       |   |   |   |   +-- consumer/
|   |       |   |   |   |       |-- LoanScoringConsumer.java
|   |       |   |   |   |       |-- ScoringResultConsumer.java
|   |       |   |   |   |       +-- DisbursementConsumer.java
|   |       |   |   |   |   |-- client/
|   |       |   |   |   |   |   |-- CreditBureauWebClient.java       <- implements CreditBureauPort
|   |       |   |   |   |   |   |-- CoreBankingWebClient.java        <- implements CoreBankingPort
|   |       |   |   |   |   |   |-- KycWebClient.java                <- implements KycServicePort
|   |       |   |   |   |   |   |-- NotificationWebClient.java
|   |       |   |   |   |   |   |-- dto/
|   |       |   |   |   |   |   |   |-- DisbursementRequest.java
|   |       |   |   |   |   |   |   |-- DisbursementResponse.java
|   |       |   |   |   |   |   |   |-- NotificationRequest.java
|   |       |   |   |   |   |   |   +-- KycVerificationResponse.java
|   |       |   |   |   |   |-- metrics/
|   |       |   |   |   |   |   |   +-- PrometheusMetricsAdapter.java
|   |       |   |   |   |   |-- redis/
|   |       |   |   |   |   |   |   |-- RedisIdempotencyAdapter.java     <- implements IdempotencyPort
|   |       |   |   |   |   |   |   +-- RefreshTokenRedisAdapter.java
|   |       |   |   |   +-- security/
|   |       |   |   |       |-- JwtService.java
|   |       |   |   |       |-- JwtAuthenticationFilter.java
|   |       |   |   |       +-- SecurityConfig.java
|   |       |   |   |
|   |       |   |   +-- config/
|   |       |   |       |-- R2dbcConfig.java
|   |       |   |       |-- KafkaConfig.java
|   |       |   |       |-- RedisConfig.java
|   |       |   |       |-- ResilienceConfig.java                <- Circuit Breaker beans
|   |       |   |       |-- WebClientConfig.java
|   |       |   |       |-- MdcContextLifter.java
|   |       |   |       |-- MetricsConfig.java
|   |       |   |       +-- OpenApiConfig.java
|   |       |   |
|   |       |   |   +-- resources/
|   |       |   |   |
|   |       |   |   +-- util/
|   |       |   |       +-- CorrelationIdHelper.java
|   |       |       |-- application.yml
|   |       |       |-- logback-spring.xml
|   |       |       +-- db/migration/
|   |       |           |-- V1__create_customers.sql
|   |       |           |-- V2__create_loans.sql
|   |       |           |-- V3__create_loan_offers.sql
|   |       |           |-- V4__create_kyc_verifications.sql
|   |       |           |-- V5__create_repayment_schedule.sql
|   |       |           |-- V6__create_outbox_events.sql
|   |       |           |-- V7__create_audit_logs.sql
|   |       |           |-- V8__add_auth_fields_to_customers.sql
|   |       |           +-- V9__add_timestamps_to_loan_offers.sql

> **📝 Update (Post-Implementation):** Two additional migrations were added: V8__add_auth_fields_to_customers.sql (password_hash, role) for authentication, and V9__add_timestamps_to_loan_offers.sql (created_at, updated_at) for audit trail completeness.
|   |       |
|   |       +-- test/java/az/yelobank/loan/
|   |           |-- unit/
|   |           |   |-- AuthServiceTest.java
|   |           |   |-- FinalApprovalServiceTest.java
|   |           |   |-- KycOrchestrationServiceTest.java
|   |           |   |-- LoanApplicationServiceTest.java
|   |           |   |-- OfferAcceptanceServiceTest.java
|   |           |   |-- OfferGenerationServiceTest.java
|   |           |   |-- CreditScoringServiceTest.java
|   |           +-- domain/
|   |               +-- LoanTest.java
|   |           |   |-- LoanApplicationServiceTest.java
|   |           |   |-- OfferGenerationServiceTest.java
|   |           |   +-- CreditScoringServiceTest.java
|   |           |-- reactive/
|   |           |   +-- LoanFlowStepVerifierTest.java            <- uses StepVerifier
|   |           |-- integration/
|   |           |   +-- LoanIntegrationTest.java                 <- uses Testcontainers
|   |           +-- api/
|   |       +-- test/resources/
|   |   +-- Dockerfile
|   |           +-- application-test.yml
|   |               |-- AdminControllerWebTest.java
|   |               |-- AuthControllerWebTest.java
|   |               +-- LoanControllerWebTest.java
|   |               +-- LoanControllerWebTest.java               <- uses WebTestClient
|   |
|   |-- mock-credit-bureau/
|   |   |-- build.gradle.kts
|   |   +-- src/main/
|   |       |-- java/az/yelobank/mock/creditbureau/
|   |       |   |-- MockCreditBureauApplication.java
|   |       |   |-- controller/
|   |       |   |   +-- CreditBureauController.java
|   |       |   |       ENDPOINT: GET /credit-score/{finCode}
|   |       |   |       RESPONSE: { "finCode": "...", "score": 720, "riskLevel": "LOW" }
|   |       |   |       LOGIC: configurable via env var MOCK_SCORE (fixed value)
|   |       |   |              or random 300-850 if MOCK_SCORE not set
|   |       |   |       ENV VARS:
|   |       |   |         MOCK_SCORE      = fixed score to return (optional)
|   |       |   |         MOCK_DELAY_MS   = artificial delay in ms (default 200)
|   |       |   |         MOCK_FAIL_RATE  = failure rate 0.0-1.0 (default 0.0)
|   |       |   +-- config/
|   |       |       +-- MockBureauConfig.java
|   |       +-- resources/
|   |   +-- Dockerfile
|   |           +-- application.yml                              <- server.port=8082
|   |
|   |-- mock-core-banking/
|   |   |-- build.gradle.kts
|   |   +-- src/main/
|   |       |-- java/az/yelobank/mock/corebanking/
|   |       |   |-- MockCoreBankingApplication.java
|   |       |   |-- controller/
|   |       |   |   +-- CoreBankingController.java
|   |       |   |       ENDPOINT 1: POST /disburse
|   |       |   |         REQUEST:  { "loanId": "...", "customerId": "...",
|   |       |   |                     "amount": 5000.00, "currency": "AZN" }
|   |       |   |         RESPONSE: { "transactionId": "...", "status": "SUCCESS",
|   |       |   |                     "disbursedAt": "2025-01-01T10:00:00" }
|   |       |   |       ENDPOINT 2: GET /account/{customerId}/balance
|   |       |   |         RESPONSE: { "customerId": "...", "balance": 12500.00,
|   |       |   |                     "currency": "AZN" }
|   |       |   |       ENV VARS:
|   |       |   |         MOCK_CBS_FAIL   = true to simulate disbursement failure
|   |       |   |         MOCK_DELAY_MS   = artificial delay (default 300)
|   |       |   +-- config/
|   |       |       +-- MockCbsConfig.java
|   |       +-- resources/
|   |   +-- Dockerfile
|   |           +-- application.yml                              <- server.port=8083
|   |
|   |-- mock-kyc-service/
|   |   |-- build.gradle.kts
|   |   +-- src/main/
|   |       |-- java/az/yelobank/mock/kyc/
|   |       |   |-- MockKycApplication.java
|   |       |   |-- controller/
|   |       |   |   +-- KycController.java
|   |       |   |       ENDPOINT: POST /verify (multipart/form-data)
|   |       |   |         FIELDS:   selfie (image file)
|   |       |   |                   document_front (image file)
|   |       |   |                   document_back (image file)
|   |       |   |                   fin_code (string)
|   |       |   |         RESPONSE: { "match_score": 0.91,
|   |       |   |                     "verification_status": "VERIFIED",
|   |       |   |                     "extracted_data": {
|   |       |   |                       "full_name": "Test User",
|   |       |   |                       "fin_code": "1234567",
|   |       |   |                       "date_of_birth": "1990-05-15",
|   |       |   |                       "document_expiry": "2030-01-01" } }
|   |       |   |       ENV VARS:
|   |       |   |         MOCK_KYC_SCORE    = match score 0.0-1.0 (default 0.91)
|   |       |   |         MOCK_KYC_SCENARIO = PASS | FAIL | TIMEOUT | ERROR
|   |       |   |-- model/
|   |       |   |   |-- KycVerificationRequest.java
|   |       |   |   +-- KycVerificationResponse.java
|   |       |   +-- config/
|   |       |       +-- MockKycConfig.java
|   |       +-- resources/
|   |   +-- Dockerfile
|   |           +-- application.yml                              <- server.port=8084
|   |
|   +-- mock-notification/
|       |-- build.gradle.kts
|       +-- src/main/
|           |-- java/az/yelobank/mock/notification/
|           |   |-- MockNotificationApplication.java
|           |   |-- controller/
|           |   |   +-- NotificationController.java
|           |   |       ENDPOINT: POST /notify
|           |   |         REQUEST:  { "customerId": "...",
|           |   |                     "type": "LOAN_OFFER_READY | KYC_FAILED | LOAN_APPROVED
|           |   |                              | LOAN_DISBURSED | MANUAL_REVIEW_REQUIRED",
|           |   |                     "channel": "EMAIL | SMS | PUSH",
|           |   |                     "message": "..." }
|           |   |         RESPONSE: { "notificationId": "...", "status": "SENT",
|           |   |                     "sentAt": "..." }
|           |   |         NOTE: Does NOT send real emails/SMS. Logs to console only.
|           |   +-- config/
|           |       +-- MockNotificationConfig.java
|           +-- resources/
|               +-- application.yml                              <- server.port=8085
|
+-- monitoring/
    |-- prometheus.yml                                           <- scrape all services
    |-- loki-config.yml
    |-- promtail-config.yml
    +-- grafana/
        +-- dashboards/
        +-- provisioning/
            +-- dashboards/
            |   +-- dashboard.yml
            +-- datasources/
                +-- datasource.yml
            +-- yelobank-dashboard.json                     <- importable dashboard
```

---

## 11. GRADLE MULTI-MODULE SETUP

### settings.gradle.kts (root level)
```kotlin
rootProject.name = "yelobank-loan-service"

include(
    "services:api-gateway",
    "services:loan-processing",
    "services:mock-credit-bureau",
    "services:mock-core-banking",
    "services:mock-kyc-service",
    "services:mock-notification"
)
```

### Root build.gradle.kts
```kotlin
plugins {
    java
    id("org.springframework.boot") version "3.2.5" apply false
    id("io.spring.dependency-management") version "1.1.4" apply false
}

subprojects {
    apply(plugin = "java")
    apply(plugin = "io.spring.dependency-management")

    java {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    repositories {
        mavenCentral()
    }
}
```

---

## 12. DEVELOPMENT PHASES

### Phase 1 — Infrastructure (Days 1-2)
- [ ] docker-compose.yml with all services
- [ ] Flyway migrations (all 7 tables)
- [ ] Verify all containers start cleanly
- [ ] DataGrip connected to PostgreSQL

### Phase 2 — Auth + Gateway (Days 3-4)
- [x] JWT registration and login
- [x] Refresh token in Redis
- [x] Gateway routing + JWT validation filter
- [x] Rate limiting in Gateway

### Phase 3 — Core Loan Flow (Week 1-2)
- [ ] Submit application (idempotency via Redis)
- [ ] Credit scoring (mock bureau + circuit breaker)
- [ ] Offer generation
- [ ] Offer acceptance (optimistic locking)

### Phase 4 — KYC Flow (Week 2)
- [x] Mock KYC service (multipart upload)
- [x] KYC integration in loan flow
- [x] Manual review path for failures
- [x] Audit logging throughout
- [x] Resilience4j circuit breaker for KYC dependency
- [x] FIN-prefix based deterministic KYC test scenarios

**Phase 4 summary:** The loan-processing service now exposes a customer-protected multipart KYC upload endpoint, calls a dedicated mock KYC service through a separately qualified WebClient, stores verification results, updates loan status to `KYC_PASSED`, `KYC_FAILED`, or `PENDING_MANUAL_REVIEW`, and writes audit entries inside the reactive chain. The mock KYC service supports scenario-based testing plus deterministic FIN-prefix outcomes (this is not fully implemented)(`33` = fail, `77` = pass).

### Phase 5 — Disbursement + Repayment (Week 2-3)
- [x] Admin manual review endpoint for KYC failures
- [x] Document signing endpoint and `DOCUMENTS_SIGNED` transition
- [x] Final approval transition with transactional outbox entry
- [x] Outbox relay scheduler publishing `LOAN_APPROVED` events
- [x] Mock Core Banking service scaffold
- [x] Mock CBS integration + circuit breaker
- [x] Compensating transaction on failure
- [x] Repayment schedule generation
- [x] Swagger/OpenAPI documentation for authenticated and multipart APIs

**Phase 5 summary:** Disbursement and repayment are complete. Manual KYC review, customer document signing, final approval, transactional outbox, Kafka relay, mock Core Banking, CBS integration with Resilience4j, failure compensation, repayment schedule generation, and Swagger/OpenAPI documentation are implemented. Approved loans are published through the outbox to Kafka topic `loan-approvals`, consumed by `DisbursementConsumer`, disbursed through the mock CBS, transitioned to `DISBURSED`, given repayment installments with the reducing-balance method, then moved to `ACTIVE`. Failed CBS calls transition loans to `DISBURSED_FAILED` and write audit entries for manual intervention.

### Phase 6 — Observability (Week 3)
- [x] Prometheus metrics (custom + actuator)
- [x] Grafana dashboard
- [x] Loki log aggregation
- [x] Correlation IDs in all logs

**Phase 6 summary:** Complete observability stack implemented with Prometheus metrics, Loki log aggregation, Grafana dashboard, and end-to-end correlation ID tracing. Custom business metrics were refactored to comply with hexagonal architecture principles by introducing a MetricsPort interface and PrometheusMetricsAdapter in the infrastructure layer. All application services now depend on the port interface rather than direct Micrometer Counter injection, ensuring proper separation of concerns. Domain layer verified to have ZERO Spring imports. Grafana dashboard queries fixed to use correct labels matching the actual environment.

### Phase 7 — Testing (Week 3-4)
- [x] Unit tests (JUnit 5 + Mockito) - 8 test classes
- [x] Reactive tests (StepVerifier) - 1 test class
- [x] Integration tests (Testcontainers) - 1 test class with Kafka debug
- [x] API tests (WebTestClient) - 3 test classes with security config

> **📝 Update (Post-Implementation):** API tests use `@WebFluxTest` with `@Import({SecurityConfig.class, JwtAuthenticationFilter.class})` to properly load security context without full Spring context. Test configuration uses application-test.yml with in-memory H2 R2DBC to isolate tests from external dependencies.
- [x] Test configuration (application-test.yml)
- [x] Kafka integration test passing

### Phase 8 — Report Writing (Week 4)
- [ ] All diagrams created in draw.io
- [ ] All report sections written
- [ ] Screenshots and results captured
- [ ] Defense preparation

---

## 13. CURRENT STATE

> Phase 7 complete.

## 14. IN PROGRESS

> Phase 8 — Report Writing

## 15. NEXT UP

> Report writing and defense preparation

---

## 16. KEY DECISIONS LOG
*(See DECISIONS.md for full reasoning)*

| Decision                | Choice                     | Alternative Considered     |
|-------------------------|----------------------------|----------------------------|
| Build tool              | Gradle Kotlin DSL          | Maven                      |
| Java version            | Java 17                    | Java 21                    |
| Reactive framework      | WebFlux                    | Spring MVC                 |
| Saga type               | Orchestration              | Choreography               |
| KYC integration         | Mock SIMA service          | Skip KYC entirely          |
| Event delivery          | Outbox Pattern             | Direct Kafka publish       |
| JWT algorithm           | HS256                      | RS256                      |
| Status updates          | Polling                    | WebSockets                 |
| DB migrations           | Flyway                     | Manual SQL                 |
| Architecture approach   | Hybrid Clean + Hexagonal   | Pure Hexagonal             |
| Retry implementation    | Reactor Retry.backoff()    | Resilience4j RetryRegistry |
| Idempotency scope       | Submission + Disbursement  | Submission only            |

---

## 17. MENTOR'S TOPICS — COVERAGE MAP

| Topic                          | Covered In                                        |
|---|---|
| N+1 Select Problem             | R2DBC query design + report section               |
| JOIN FETCH Optimization        | Loan + offer + schedule queries                   |
| Optimistic Locking             | Offer acceptance (version field on loans table)   |
| Pessimistic Locking            | Final approval step                               |
| DB Normalization/Denormalization | Schema design + DECISIONS.md                    |
| CAP Theorem                    | Report: Consistency chosen over Availability      |
| Strong vs Eventual Consistency | Saga design discussion in report                  |
| SAGA Pattern (Orchestration)   | Full 9-stage loan flow                            |
| Compensating Transactions      | Disbursement failure handler                      |
| Outbox Pattern                 | Approval -> Kafka relay scheduler                 |
| Idempotency / Idempotent Consumer | Application submission (Redis key check)       |
| ACID Transactions              | Each saga step boundary                           |
| Deadlocks                      | Locking strategy section in report                |
| Async Processing               | All Kafka consumers                               |
| Rate Limiting                  | Gateway Redis token bucket                        |
| Circuit Breaker Pattern        | All external service calls (Resilience4j)         |

---

## 18. REPORT CHAPTER OUTLINE

1.  Cover Page
2.  Abstract (Azerbaijani + English)
3.  Acknowledgements
4.  Table of Contents
5.  Professional Environment
    - YeloBank company presentation
    - Organizational structure
    - Interview with mentor
6.  Introduction
    - What is reactive programming and why banks use it
    - Problem statement
    - Objectives
7.  System Architecture
    - High-level architecture diagram
    - Hexagonal architecture explanation
    - Service responsibilities
8.  Database Design
    - ERD diagram
    - Schema decisions
    - Locking strategy
9.  Reactive Programming Deep Dive
    - WebFlux vs traditional Spring MVC
    - Mono and Flux explained
    - R2DBC vs JPA
10. SAGA Implementation
    - 9-stage flow diagram
    - Orchestration vs Choreography decision
    - Compensating transactions
11. Reliability Patterns
    - Circuit Breaker (Resilience4j)
    - Outbox Pattern
    - Idempotency
    - Rate Limiting
12. KYC & Biometric Verification
    - SIMA KYC explanation
    - Mock implementation rationale
    - Integration design
13. Observability
    - Prometheus metrics
    - Grafana dashboards (screenshots)
    - Loki centralized logging
    - Correlation IDs
14. Testing Strategy
    - Unit tests
    - Reactive tests (StepVerifier)
    - Integration tests (Testcontainers)
    - API tests (WebTestClient)
15. Results
    - API response screenshots
    - Grafana dashboard screenshots
    - Test results
16. Discussion
    - CAP theorem tradeoffs
    - Consistency model choices
    - Limitations
    - Future improvements
17. Conclusion
18. Personal Assessment
19. References

---

*Last updated: Project start*
*Next update: After Phase 1 complete*
