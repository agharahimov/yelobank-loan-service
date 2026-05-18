# YeloBank Loan Processing - Observability Implementation Guide

## Overview
This guide provides complete production-ready implementation steps for the observability stack of the YeloBank Loan Processing System.

## Implementation Summary

### 1. Spring Boot Actuator Configuration

**File**: `services/loan-processing/src/main/resources/application.yml`

Enhanced with comprehensive metrics configuration:
- Exposed endpoints: health, info, prometheus, metrics, env, configprops
- JVM metrics enabled
- Process metrics enabled
- HikariCP metrics enabled
- Kafka metrics enabled
- Logback metrics enabled
- System metrics enabled
- HTTP request metrics with percentiles (p50, p95, p99) and SLOs
- Distribution percentiles for HTTP server and client requests

**File**: `services/api-gateway/src/main/resources/application.yml`

Enhanced with:
- Prometheus endpoint enabled
- Metrics tags (application, environment, service)
- HTTP request metrics with percentiles
- JVM, process, system, cache metrics enabled

### 2. Resilience4j Metrics Configuration

**File**: `services/loan-processing/src/main/resources/application.yml`

Added Resilience4j configuration:
- Circuit Breaker: sliding window size 10, failure rate threshold 50%, slow call threshold 2s
- Retry: max attempts 3, wait duration 1s
- Time Limiter: timeout 3s
- Instances configured for: creditBureauCircuitBreaker, kycServiceCircuitBreaker, coreBankingCircuitBreaker

### 3. Custom Business Metrics

**File**: `services/loan-processing/src/main/java/az/yelobank/loan/config/MetricsConfig.java`

Enhanced with comprehensive business metrics:

**Hexagonal Architecture Compliance:**
- Custom metrics are implemented following hexagonal architecture principles
- Application services depend on `MetricsPort` interface, not direct Micrometer Counter injection
- Infrastructure layer implements `MetricsPort` via `PrometheusMetricsAdapter`
- Domain layer has ZERO Spring/framework imports
- This separation enables easy swapping of metrics implementation without changing application logic

**Port Interface:**
- File: `services/loan-processing/src/main/java/az/yelobank/loan/application/port/out/MetricsPort.java`
- Defines methods for all business metrics:
  - `incrementLoanApplicationsReceived()`
  - `incrementLoanApproved()`
  - `incrementLoanRejected()`
  - `incrementLoanActivated()`
  - `incrementKycPassed()`
  - `incrementKycFailed()`
  - `incrementDisbursementSuccess()`
  - `incrementDisbursementFailure()`
  - `incrementDisbursementRetry()`

**Adapter Implementation:**
- File: `services/loan-processing/src/main/java/az/yelobank/loan/infrastructure/metrics/PrometheusMetricsAdapter.java`
- Implements `MetricsPort` using Micrometer Counter
- Lives in infrastructure layer where it belongs
- Injects all Counter beans via `@Qualifier` and delegates to them

**Counters** (Business Metrics):
- loanApplicationsReceived - Total loan applications received
- loanActivationsCounter - Total loans that reached ACTIVE status
- loanRejectedCounter - Total loans rejected at any stage
- creditScoreRequests - Total credit score requests made
- creditScoreSuccess - Successful credit score retrievals
- creditScoreFailed - Failed credit score retrievals
- offerGeneratedCounter - Total loan offers generated
- offerAcceptedCounter - Total loan offers accepted by customers
- kycPassedCounter - KYC verifications that passed
- kycFailedCounter - KYC verifications that failed
- kycManualReviewCounter - KYC verifications requiring manual review
- documentsSignedCounter - Total loan documents signed
- loanApprovedCounter - Total loans approved for disbursement
- disbursementSuccessCounter - Successful CBS disbursements
- disbursementFailureCounter - Failed CBS disbursements
- disbursementRetryCounter - Disbursement retry attempts
- repaymentScheduleGeneratedCounter - Total repayment schedules generated

**Gauges** (Current State):
- outboxPendingGauge - Outbox events pending Kafka publish (updates every 30s)

**Timers** (Performance Tracking):
- creditScoreTimer - Time taken to retrieve credit score
- kycVerificationTimer - Time taken for KYC verification
- disbursementTimer - Time taken for CBS disbursement
- loanProcessingTimer - Total time from application to activation

### 4. Prometheus Scraping Configuration

**File**: `monitoring/prometheus.yml`

Enhanced with:
- Global labels: cluster, environment
- Scrape jobs for all services:
  - loan-processing (15s interval)
  - api-gateway (15s interval)
  - mock-credit-bureau (30s interval)
  - mock-core-banking (30s interval)
  - mock-kyc-service (30s interval)
  - mock-notification (30s interval)
- Service and application labels for each target

### 5. Loki + Promtail Integration

**Files**: `monitoring/loki-config.yml`, `monitoring/promtail-config.yml`

Already configured correctly:
- Loki: TSDB storage, 168h retention
- Promtail: Docker service discovery, automatic label extraction from docker-compose

### 6. Enterprise-Grade Grafana Dashboard

**File**: `monitoring/grafana/dashboards/yelobank-dashboard.json`

Created comprehensive dashboard with 4 sections:

**SECTION 1 — System Health**
- Service Health Status (stat - UP count)
- JVM Heap Memory Used (timeseries)
- CPU Usage (timeseries)

**SECTION 2 — Reactive Metrics**
- Request Throughput RPS (timeseries)
- HTTP Latency p95 (timeseries)
- Concurrent Requests (timeseries)
- Event Processing Rate (timeseries)
- WebFlux Threads (timeseries)

**SECTION 3 — Business Metrics**
- Total Loan Applications (stat)
- Loan Status Distribution (bargauge)
- KYC Pass Rate (gauge with thresholds)
- Disbursement Success (stat)

**SECTION 4 — Messaging**
- Outbox Pending Events (gauge with thresholds)
- Kafka Producer Rate (timeseries)
- Repository Operation Duration (timeseries)

**Dashboard Details:**
- UID: `yelobank-ops-001`
- Refresh: 30s
- Time range: Last 1 hour
- Total panels: 19 (including row headers)

## Verification Steps

### 1. Verify Spring Boot Actuator Endpoints

**Loan Processing Service:**
```bash
# Health check
curl http://localhost:8081/actuator/health

# Prometheus metrics
curl http://localhost:8081/actuator/prometheus

# Metrics endpoint
curl http://localhost:8081/actuator/metrics

# Environment info
curl http://localhost:8081/actuator/env
```

**API Gateway:**
```bash
# Health check
curl http://localhost:8080/actuator/health

# Prometheus metrics
curl http://localhost:8080/actuator/prometheus

# Metrics endpoint
curl http://localhost:8080/actuator/metrics
```

**Expected Output:**
- Health endpoint should return `{"status":"UP"}`
- Prometheus endpoint should return Prometheus format metrics
- Metrics endpoint should return JSON with available metrics

### 2. Verify Prometheus Scraping

**Access Prometheus UI:**
```
http://localhost:9090
```

**Check Targets:**
- Navigate to Status → Targets
- Verify all services are UP:
  - loan-processing
  - api-gateway
  - mock-credit-bureau
  - mock-core-banking
  - mock-kyc-service
  - mock-notification

**Test Prometheus Queries:**
```promql
# Check if metrics are being scraped
up{job="loan-processing"}

# Check JVM metrics
jvm_memory_used_bytes{application="loan-processing"}

# Check HTTP metrics
http_server_requests_seconds_count{application="loan-processing"}

# Check custom business metrics
yelobank_loans_applications_received_total
```

### 3. Verify Grafana Datasources

**Access Grafana UI:**
```
http://localhost:3000
```
Credentials: admin / admin

**Check Datasources:**
- Navigate to Configuration → Data Sources
- Verify Prometheus datasource is connected (green check)
- Verify Loki datasource is connected (green check)

**Test Datasources:**
- Click Prometheus datasource → Test
- Click Loki datasource → Test

### 4. Verify Loki Log Aggregation

**Access Loki UI:**
```
http://localhost:3100
```

**Test Loki Query:**
```
{application="loan-processing"}
```

**Expected Output:**
- Should see logs from loan-processing service
- Logs should include correlationId field
- Logs should be in JSON format

### 5. Verify Dashboard Loading

**Access Dashboard:**
```
http://localhost:3000/d/yelobank-ops-001
```

**Expected Behavior:**
- Dashboard should load with all 4 sections visible
- Panels should show data or "No Data" (if no traffic yet)
- No query errors should be visible

## Test Traffic Generation

### 1. Generate Loan Application Traffic

```bash
# Register a user
curl -X POST http://localhost:8080/auth/register \
  -H "Content-Type: application/json" \
  -d '{
    "fullName": "Test User",
    "finCode": "1234567",
    "email": "test@example.com",
    "phone": "+994500000000",
    "password": "TestPassword123!"
  }'

# Login to get token
curl -X POST http://localhost:8080/auth/login \
  -H "Content-Type: application/json" \
  -d '{
    "finCode": "1234567",
    "password": "TestPassword123!"
  }'

# Save the access token from response

# Submit loan application (replace TOKEN with actual token)
curl -X POST http://localhost:8080/api/v1/loans \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer TOKEN" \
  -d '{
    "amount": 5000.00,
    "termMonths": 12,
    "purpose": "Personal loan"
  }'
```

### 2. Generate Load Test with Apache Bench

```bash
# Install Apache Bench if not available
# macOS: brew install httpd

# Generate 100 requests to loan applications endpoint
ab -n 100 -c 10 -p loan-application.json \
  -T application/json \
  -H "Authorization: Bearer TOKEN" \
  http://localhost:8080/api/v1/loans
```

Create `loan-application.json`:
```json
{
  "amount": 5000.00,
  "termMonths": 12,
  "purpose": "Personal loan"
}
```

### 3. Generate Load Test with wrk

```bash
# Install wrk
# macOS: brew install wrk

# Generate sustained load
wrk -t4 -c100 -d30s \
  -H "Authorization: Bearer TOKEN" \
  -s loan-application.lua \
  http://localhost:8080/api/v1/loans
```

Create `loan-application.lua`:
```lua
request = function()
  local body = '{"amount":5000.00,"termMonths":12,"purpose":"Personal loan"}'
  return wrk.format('POST', '/api/v1/loans', {
    ['Content-Type'] = 'application/json',
    ['Authorization'] = 'Bearer TOKEN'
  }, body)
end
```

### 4. Simulate Circuit Breaker Failures

```bash
# Set mock credit bureau to fail
docker-compose restart mock-credit-bureau
# Set MOCK_CREDIT_BUREAU_FAIL_RATE=1.0 in docker-compose.yml

# Submit loan applications to trigger circuit breaker
curl -X POST http://localhost:8080/api/v1/loans \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer TOKEN" \
  -d '{
    "amount": 5000.00,
    "termMonths": 12,
    "purpose": "Personal loan"
  }'

# Observe circuit breaker state in dashboard
```

### 5. Simulate Disbursement Failures

```bash
# Set mock CBS to fail
docker-compose restart mock-core-banking
# Set MOCK_CBS_FAIL=true in docker-compose.yml

# Complete loan flow to disbursement stage
# Observe disbursement retry metrics in dashboard
```

## Common Mistakes and Fixes

### Mistake 1: Metrics Not Appearing in Grafana

**Symptom:** Dashboard shows "No Data" for custom metrics

**Root Cause:** Metrics not being scraped or labels don't match

**Fix:**
1. Verify Prometheus target is UP: http://localhost:9090/targets
2. Check if metrics appear in Prometheus: http://localhost:9090/graph
3. Verify label consistency - use `application=loan-processing` consistently
4. Check if service is exposing /actuator/prometheus endpoint

### Mistake 2: Loki Logs Not Appearing

**Symptom:** Logs panel shows "No Data"

**Root Cause:** Promtail not shipping logs or label mismatch

**Fix:**
1. Check Promtail logs: `docker logs yelobank-promtail`
2. Verify Promtail can access Docker socket: `/var/run/docker.sock`
3. Check Loki is receiving logs: http://localhost:3100
4. Verify label query matches: `{application="loan-processing"}`

### Mistake 3: Circuit Breaker Metrics Not Showing

**Symptom:** Reliability Engineering section shows no data

**Root Cause:** Resilience4j metrics not enabled or circuit breaker not triggered

**Fix:**
1. Verify `registerHealthIndicator: true` in Resilience4j config
2. Generate traffic to trigger circuit breaker
3. Check if metrics are exposed: `curl http://localhost:8081/actuator/metrics | grep resilience4j`
4. Verify circuit breaker instance names match configuration

### Mistake 4: Kafka Metrics Not Showing

**Symptom:** Messaging & Database section shows no Kafka data

**Root Cause:** Kafka metrics not enabled or no consumer activity

**Fix:**
1. Verify `management.metrics.enable.kafka: true` in application.yml
2. Check if Kafka consumer is running: `docker logs yelobank-loan-processing`
3. Generate loan applications to trigger Kafka events
4. Verify consumer is consuming: Check Kafka topics

### Mistake 5: High Memory Usage in Dashboard

**Symptom:** JVM Heap shows high usage constantly

**Root Cause:** Memory leak or insufficient heap allocation

**Fix:**
1. Check if outbox gauge subscription is properly disposed
2. Verify reactive subscriptions are not accumulating
3. Increase JVM heap in docker-compose.yml: `JAVA_OPTS=-Xmx512m`
4. Check for memory leaks using VisualVM or JProfiler

## Dashboard Panel Reference

### Actual Panel Configuration (yelobank-dashboard.json)

**Section 1 - System Health:**
1. Service Health Status (stat - UP count for loan-processing and api-gateway)
2. JVM Heap Memory (timeseries - used vs max)
3. CPU Usage (timeseries - process_cpu_usage * 100)

**Section 2 - Reactive Metrics:**
4. Request Throughput RPS (timeseries - rate of http_server_requests_seconds_count)
5. HTTP Latency p95 (timeseries - histogram_quantile 0.95)
6. Concurrent Requests (timeseries - http_server_requests_active_seconds_active_count)
7. Event Processing Rate (timeseries - rate of spring_kafka_listener_seconds_count)
8. WebFlux Threads (timeseries - jvm_threads_live_threads)

**Section 3 - Business Metrics:**
9. Total Loan Applications (stat - yelobank_loans_applications_received_total)
10. Loan Status Distribution (bargauge - activated, rejected, approved)
11. KYC Pass Rate (gauge with thresholds - passed / (passed + failed + 1) * 100)
12. Disbursement Success (stat - yelobank_disbursement_success_total)

**Section 4 - Messaging:**
13. Outbox Pending Events (gauge with thresholds - yelobank_outbox_pending)
14. Kafka Producer Rate (timeseries - rate of spring_kafka_template_seconds_count)
15. Repository Operation Duration (timeseries - spring_data_repository_invocations_seconds)

## Next Steps

1. **Rebuild and Restart Services:**
```bash
./gradlew clean build
docker compose down
docker compose up -d
```

2. **Wait for Services to Start:**
```bash
# Check all services are healthy
docker compose ps
```

3. **Verify Metrics Flow:**
- Access Prometheus: http://localhost:9090
- Access Grafana: http://localhost:3000
- Access Loki: http://localhost:3100

4. **Generate Test Traffic:**
- Use the test traffic generation commands above
- Monitor dashboard for data appearance

5. **Capture Screenshots for Defense:**
- Take screenshots of each dashboard section
- Capture Prometheus target status
- Capture Grafana datasource configuration
- Document verification steps

## Architecture Diagram

```
┌─────────────────────────────────────────────────────────────┐
│                    YeloBank Observability Stack               │
├─────────────────────────────────────────────────────────────┤
│                                                               │
│  ┌──────────────┐    ┌──────────────┐    ┌──────────────┐  │
│  │   Services   │───▶│  Prometheus   │───▶│   Grafana    │  │
│  │              │    │              │    │              │  │
│  │  - Gateway   │    │  Scrape:15s  │    │  Dashboard   │  │
│  │  - Loan Proc │    │  Retention:15d│    │  Alerting   │  │
│  │  - Mocks     │    │              │    │              │  │
│  └──────────────┘    └──────────────┘    └──────────────┘  │
│         │                                      ▲              │
│         │                                      │              │
│         ▼                                      │              │
│  ┌──────────────┐    ┌──────────────┐         │              │
│  │   Loki       │◀───│  Promtail    │─────────┘              │
│  │              │    │              │                        │
│  │  Logs:168h   │    │  Ship Logs   │                        │
│  │  TSDB Storage│    │  Docker SD   │                        │
│  └──────────────┘    └──────────────┘                        │
│                                                               │
└─────────────────────────────────────────────────────────────┘
```

## Metrics Hierarchy

```
yelobank.loan.*
├── applications.received
├── loans.activated
├── loans.rejected
├── credit.score.requests
├── credit.score.success
├── credit.score.failed
├── offers.generated
├── offers.accepted
├── kyc.passed
├── kyc.failed
├── kyc.manual_review
├── documents.signed
├── loans.approved
├── disbursement.success
├── disbursement.failure
├── disbursement.retried
├── repayment.schedule.generated
└── outbox.pending

jvm.*
├── memory.used_bytes
├── memory.max_bytes
├── threads.live
├── gc.pause.seconds
└── process.cpu.seconds

http.server.requests.*
├── count
├── sum
└── seconds (histogram)

resilience4j.*
├── circuitbreaker.state
├── circuitbreaker.calls
└── retry.calls

kafka.*
├── consumer.records.consumed
├── consumer.lag
└── producer.record.send

hikaricp.*
├── connections.active
├── connections.idle
└── connections.pending
```

## Security Considerations

1. **Grafana Authentication:**
   - Default credentials: admin/admin
   - Change password in production
   - Enable anonymous access only for read-only dashboards

2. **Prometheus Security:**
   - No authentication by default
   - Use reverse proxy with authentication in production
   - Restrict access to internal network

3. **Loki Security:**
   - No authentication by default
   - Use reverse proxy in production
   - Implement access control at network level

## Performance Tuning

1. **Prometheus Scraping Interval:**
   - Development: 15s
   - Production: 30s-60s
   - High cardinality metrics: 60s+

2. **Grafana Refresh Rate:**
   - Development: 30s
   - Production: 60s-120s
   - Heavy dashboards: 300s+

3. **Loki Retention:**
   - Development: 168h (7 days)
   - Production: 30d-90d
   - Compliance requirements may dictate longer

## Troubleshooting Commands

```bash
# Check all services health
docker compose ps

# View service logs
docker logs yelobank-loan-processing
docker logs yelobank-prometheus
docker logs yelobank-grafana
docker logs yelobank-loki
docker logs yelobank-promtail

# Restart specific service
docker compose restart loan-processing
docker compose restart prometheus
docker compose restart grafana

# Check metrics endpoint
curl http://localhost:8081/actuator/prometheus | grep yelobank

# Test Prometheus query
curl 'http://localhost:9090/api/v1/query?query=up'

# Test Loki query
curl 'http://localhost:3100/loki/api/v1/query?query={application="loan-processing"}'
```

## Summary

This implementation provides:
- ✅ Comprehensive Spring Boot Actuator metrics
- ✅ Micrometer Prometheus integration with hexagonal architecture
- ✅ Resilience4j circuit breaker and retry metrics
- ✅ Kafka consumer and producer metrics
- ✅ Custom business metrics for loan flow (via MetricsPort)
- ✅ JVM, process, system metrics
- ✅ PostgreSQL HikariCP metrics
- ✅ Redis metrics
- ✅ HTTP latency and throughput metrics
- ✅ Loki log aggregation with correlation ID tracing
- ✅ Enterprise-grade Grafana dashboard with 4 sections (15 data panels)
- ✅ Production-ready configuration
- ✅ ARM64 (Mac M3 Pro) compatible
- ✅ Hexagonal architecture compliance (domain layer pure, application layer uses ports)

The dashboard is suitable for a banking backend defense presentation and demonstrates professional observability practices with proper architectural separation of concerns.
