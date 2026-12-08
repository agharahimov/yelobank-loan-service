# LoanFlow

LoanFlow is an internship-derived loan processing simulation extended into a full-stack portfolio project. Customers can apply for a loan, review an offer, upload synthetic KYC fixtures, sign simulated documents, and view a repayment schedule. Loan officers can review flagged applications and retry supported failed operations.

The repository uses YeloBank naming from its internship context. LoanFlow is an independent portfolio demonstration with no real financial or identity-verification services.

## Screenshots

Captured from the running local application with synthetic fixtures and accounts.

| Customer dashboard | Loan offer |
| --- | --- |
| ![Customer dashboard showing application states](screenshots/customer-dashboard.png) | ![Loan offer with amount, rate, and monthly payment](screenshots/loan-offer.png) |
| **Loan details and status history** | **Officer review workspace** |
| ![Active application with its status history](screenshots/loan-status-history.png) | ![Officer reviewing a flagged application](screenshots/officer-review.png) |

![Twelve-installment schedule with principal, interest, and remaining principal](screenshots/repayment-schedule.png)

## Features

- Customer registration, JWT authentication with refresh rotation, and customer and loan officer access controls.
- Durable application idempotency, asynchronous credit scoring, loan offers, multipart KYC, and audited manual approval or rejection.
- Transactional outbox with Kafka delivery, bounded retries and dead-letter topics, and authorized recovery routes.
- Persistent, idempotent simulated disbursement and notification delivery. Amortized repayment schedules track principal, interest, and remaining balance.
- Local monitoring for HTTP traffic, JVM usage, workflow activity, and failures.

## Architecture

```mermaid
flowchart LR
    Browser["Browser / LoanFlow UI"] -->|"HTTP, same origin"| Web["Nginx frontend"]
    Web -->|"/auth and /api HTTP"| Gateway["Spring Cloud Gateway"]
    Gateway -->|"HTTP"| Loan["Loan processing"]
    Gateway -->|"Rate-limit counters"| Redis[(Redis)]
    Loan -->|"Refresh-token state"| Redis
    Loan -->|"R2DBC, outbox, audit"| Postgres[(PostgreSQL)]
    Loan -.->|"Outbox relay publishes"| Kafka[(Kafka)]
    Kafka -.->|"Scoring, offers, approval and notification events"| Loan
    Loan -->|"HTTP score check"| Bureau["Mock credit bureau"]
    Loan -->|"HTTP multipart"| Kyc["Mock KYC"]
    Loan -->|"HTTP disbursement"| Banking["Mock core banking"]
    Loan -->|"HTTP delivery"| Notify["Mock notification"]
    Banking -->|"JDBC ledger"| Postgres
    Notify -->|"JDBC delivery log"| Postgres
    Prometheus["Prometheus"] -.->|"Scrapes metrics"| Gateway
    Prometheus -.->|"Scrapes metrics"| Loan
    Prometheus -.->|"Scrapes mock metrics"| Bureau
    Prometheus -.-> Kyc
    Prometheus -.-> Banking
    Prometheus -.-> Notify
    Promtail["Promtail"] -.->|"Ships container logs"| Loki["Loki"]
    Grafana["Grafana"] -->|"Metrics queries"| Prometheus
    Grafana -->|"Log queries"| Loki
```

The loan service combines HTTP controllers, application services, domain models, and outbound ports and adapters. Controllers call application services directly. Some ports use Reactor or adapter DTOs, and cross-cutting audit and authentication code uses repositories directly. PostgreSQL transactions couple durable workflow changes with outbox records. The relay publishes to Kafka, and consumers and mock adapters use idempotency to tolerate replay.

Some read endpoints use outbound repositories directly for projections. PostgreSQL stores loan state and application idempotency, while Redis stores refresh-token state and gateway rate-limit counters.

### Loan lifecycle

```mermaid
flowchart TD
    Pending["PENDING"] -->|"Score eligible"| Scored["SCORED"]
    Pending -->|"Low score"| Rejected["REJECTED"]
    Pending -->|"Invalid or unavailable scoring result"| ScoringFailed["SCORING_FAILED"]
    ScoringFailed -->|"Officer retries"| Pending
    Scored --> Offer["OFFER_GENERATED"]
    Offer -->|"Customer accepts"| Accepted["OFFER_ACCEPTED"]
    Accepted -->|"Customer submits synthetic fixtures"| Kyc["KYC_PENDING"]
    Kyc -->|"Pass"| Passed["KYC_PASSED"]
    Kyc -->|"Fail"| Failed["KYC_FAILED"]
    Failed --> Review["PENDING_MANUAL_REVIEW"]
    Review -->|"Officer approves"| Passed
    Review -->|"Officer rejects"| Rejected
    Passed -->|"Customer signs"| Signed["DOCUMENTS_SIGNED"]
    Signed --> Approved["APPROVED"]
    Approved -->|"Disbursement succeeds"| Disbursed["DISBURSED"]
    Approved -->|"Disbursement fails"| DisbursementFailed["DISBURSED_FAILED"]
    DisbursementFailed -->|"Officer retries"| Approved
    Disbursed -->|"Repayment schedule generated"| Active["ACTIVE"]
    Active -.->|"Independent delivery"| Notification["Disbursement notification"]
```

A transient credit bureau outage can exhaust Kafka retries and leave the loan pending for an officer retry. A notification failure does not reverse activation. An officer can request a new delivery after recovery.

## Stack and repository layout

| Area | Implementation |
| --- | --- |
| UI and edge | Browser JavaScript, HTML and CSS, Node.js development proxy, Nginx production server, Spring Cloud Gateway |
| Backend | Java 17, Spring Boot 3.2, WebFlux, Reactor, Spring Security, Gradle 8.5 |
| Storage and messaging | PostgreSQL, R2DBC, Flyway, JDBC in persistent mocks, Redis, Apache Kafka |
| Monitoring and tests | Prometheus, Grafana, Loki, Promtail, JUnit, WebTestClient, Reactor Test, Testcontainers |
| Source directories | `frontend/`, `services/` (gateway, loan processing, and four mocks), `monitoring/`, `gradle/` |

## Quick start

Use Docker Engine with Docker Compose v2 and a running daemon. The Docker build path supplies Java and Node.js. From the repository root, copy the example configuration if you do not already have a local `.env` file.

```sh
cp -n .env.example .env
```

In `.env`, set `POSTGRES_USER`, `POSTGRES_PASSWORD`, `JWT_SECRET`, `GRAFANA_ADMIN_USER`, and `GRAFANA_ADMIN_PASSWORD`. Generate unique secrets, for example with `openssl rand -hex 32`. If you already have a populated PostgreSQL volume, keep its existing credentials.

```sh
JAVA_HOME= COMPOSE_PROJECT_NAME=yelobank-phase2d ./build-all.sh
```

The script builds the six Java JARs before building and starting Compose. With no project override, `./build-all.sh` uses `yelobank-phase2d` by default and uses Java 17 from `JAVA_HOME` when available. Keep that Compose project name to reuse the existing volumes.

| Service | Default local address | Port variable |
| --- | --- | --- |
| Frontend | <http://127.0.0.1:14173> | `FRONTEND_HOST_PORT` |
| Gateway and OpenAPI | <http://127.0.0.1:18080/v3/api-docs> | `GATEWAY_HOST_PORT` |
| Grafana | <http://127.0.0.1:13000> | `GRAFANA_HOST_PORT` |
| Prometheus | <http://127.0.0.1:19090> | `PROMETHEUS_HOST_PORT` |
| PostgreSQL with optional override | `127.0.0.1:15432` | Defined in `docker-compose.datagrip.yml` |

For frontend development, leave the gateway on its default port and use Node.js 20 or later.

```sh
npm ci --prefix frontend
npm start --prefix frontend
```

Open <http://127.0.0.1:4173>. Set `FRONTEND_PORT` if you need another loopback port. To stop the Compose stack and retain its data:

```sh
docker compose -p yelobank-phase2d stop
```

## Demonstrate the workflow

1. Open the frontend and register with a unique synthetic email, synthetic phone, and an alphanumeric FIN starting with `77`. Passwords must be at least eight characters and at most 72 UTF-8 bytes.
2. Apply for a loan, wait for the offer, and accept it. Upload three synthetic JPEG, PNG, or PDF files for the selfie and document sides. Each file can be up to 5 MB.
3. When signing is available, confirm the simulated signature and wait for `ACTIVE`. Open the application history and repayment schedule.
4. To demonstrate manual review, register another synthetic customer with a FIN starting with `33`. Follow the same steps until **In manual review**. Sign in as an officer to open the queue and submit a decision with notes. The approved customer can then sign. A rejected customer sees the rejection in their workspace.

### Provision a synthetic officer

Use an existing synthetic officer when available. Otherwise, run the following from the repository root in Bash. It needs Python 3 and OpenSSL, assumes the default gateway port, and temporarily recreates only the loan-processing service. Enter a new synthetic password at the prompt.

```bash
(
  set -e
  export COMPOSE_PROJECT_NAME=yelobank-phase2d
  export LOAN_PROCESSING_PROFILES=docker,local-demo
  DEMO_STAFF_PROVISIONING_TOKEN=$(openssl rand -hex 32)
  export DEMO_STAFF_PROVISIONING_TOKEN
  trap 'LOAN_PROCESSING_PROFILES=docker DEMO_STAFF_PROVISIONING_TOKEN= docker compose up -d --no-deps --wait loan-processing' EXIT
  docker compose up -d --no-deps --wait loan-processing

  python3 - <<'PY'
import getpass, json, os, urllib.request, uuid

suffix = uuid.uuid4().hex[:12]
email = f"officer-{suffix}@example.test"
payload = {
    "fullName": "Synthetic Officer",
    "email": email,
    "finCode": "88" + suffix,
    "phone": f"+99451{int(suffix, 16) % 10**7:07d}",
    "password": getpass.getpass("Synthetic officer password: "),
}
request = urllib.request.Request(
    "http://127.0.0.1:18080/auth/demo/officers",
    data=json.dumps(payload).encode(),
    headers={
        "Content-Type": "application/json",
        "X-Demo-Provisioning-Token": os.environ["DEMO_STAFF_PROVISIONING_TOKEN"],
    },
)
with urllib.request.urlopen(request, timeout=15):
    print(f"Sign in as {email}")
PY
)
```

The exit trap restores the `docker` profile and clears the provisioning token. The synthetic officer remains available for login.

## Testing

Run the backend suite with Java 17, Gradle Wrapper, and a running Docker daemon for PostgreSQL and Kafka Testcontainers.

```sh
./gradlew test --no-daemon --max-workers=1 --console=plain
```

On macOS, if the default JDK differs, set `JAVA_HOME="$(/usr/libexec/java_home -v 17)"`. If Testcontainers cannot discover the socket, set `DOCKER_HOST` from `docker context inspect --format '{{.Endpoints.docker.Host}}'` and `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock` for Docker Desktop.

```sh
npm ci --prefix frontend
npm run lint --prefix frontend
npm run typecheck --prefix frontend
npm run build --prefix frontend
```

Run the Playwright smoke test against the running packaged frontend. It registers a synthetic customer, submits an application, opens its offer via a nested route, and signs out.

```sh
cd frontend
npx playwright install chromium
npm run test:browser
```

Set `LOANFLOW_URL` to test a different local frontend address. For broader customer and officer coverage, use the walkthrough above.

## Monitoring and database inspection

Open the provisioned **YeloBank Loan Processing – Observability Dashboard** in Grafana for HTTP, JVM, lifecycle, Kafka, outbox, and mock-delivery metrics. Check scrape status at <http://127.0.0.1:19090/targets>. In Grafana Explore, select Loki to inspect service logs and trace a request by correlation ID.

To add a loopback-only PostgreSQL endpoint for DataGrip, apply the optional override without changing volumes or credentials.

```sh
docker compose -p yelobank-phase2d \
  -f docker-compose.yml -f docker-compose.datagrip.yml \
  up -d --no-deps --wait postgres
```

Create a PostgreSQL connection in DataGrip with host `127.0.0.1`, port `15432`, database `yelobank`, and the username and password from your local `.env`. Select the `public`, `mock_core_banking`, and `mock_notifications` schemas. To remove the host binding, run `docker compose -p yelobank-phase2d up -d --no-deps --wait postgres` without the override.

## Limitations and project background

- Credit checks, KYC, document signing, banking, and notifications are simulated. The application does not move real funds or verify identities.
- Some failed events require authorized manual recovery. Dead-letter records are available for inspection.
- This is a local demonstration. Remaining dependency advisories require review before public deployment. The BCrypt length issue was addressed with a patched dependency and a server-side UTF-8 byte limit. The project makes no banking compliance claims.
- The backend began as an internship project. The portfolio extension added durable recovery, persistent banking and notification mocks, a customer and officer frontend, and a reproducible local stack.
- No license is declared. Confirm the right to publish internship-derived code and choose a license before public distribution.
