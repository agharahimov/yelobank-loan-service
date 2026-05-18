# Grafana Dashboard Fix Guide - Production Observability

## Executive Summary

This document provides a complete analysis and fix for all Grafana dashboard query issues in the YeloBank Loan Processing System observability stack.

## Root Cause Analysis

### Issue 1: Incorrect Loki Labels
**Problem**: Dashboard uses `{application="loan-processing"}` but actual Loki labels are:
- `container="yelobank-loan-processing"`
- `service="loan-processing"`
- `service_name="loan-processing"`

**Impact**: All Loki log panels show "No data"

**Fix**: Update all LogQL queries to use correct labels

### Issue 2: Wrong Prometheus Label Names
**Problem**: Dashboard uses `job="loan-processing"` but actual Prometheus labels are:
- `application="loan-processing"`
- `environment="development"`
- `service="loan-processing"`

**Impact**: Many PromQL queries show "No data"

**Fix**: Update all PromQL queries to use `application` label instead of `job`

### Issue 3: Non-existent Metrics
**Problem**: Dashboard references metrics that don't exist in the environment:
- `process_cpu_seconds_total` → actual: `process_cpu_usage` (gauge, not counter)
- `hikaricp_connections_active` → actual: `hikaricp_connections_active` (may not be exposed)
- `kafka_consumer_records_consumed_total` → actual: `spring_kafka_listener_seconds_count`
- `resilience4j_circuitbreaker_state` → Resilience4j metrics not yet exposed
- `resilience4j_retry_calls` → Resilience4j metrics not yet exposed
- `credit_score` → Custom metric not implemented
- `kafka_consumer_consumer_lag` → Not exposed by default
- `redis_commands_processed_total` → Not exposed by default
- `kafka_producer_record_send_total` → Not exposed by default

**Impact**: Panels show "No data" or query errors

**Fix**: Use available metrics or implement missing custom metrics

## Available Metrics Inventory

### Automatically Available (Spring Boot Actuator + Micrometer)

#### JVM Metrics
- `jvm_memory_used_bytes{area="heap|nonheap",id="..."}`
- `jvm_memory_max_bytes{area="heap|nonheap",id="..."}`
- `jvm_memory_committed_bytes{area="heap|nonheap",id="..."}`
- `jvm_threads_live_threads`
- `jvm_threads_peak_threads`
- `jvm_threads_daemon_threads`
- `jvm_gc_pause_seconds_count`
- `jvm_gc_pause_seconds_sum`
- `jvm_gc_pause_seconds_max`
- `jvm_classes_loaded_classes`
- `jvm_info`

#### HTTP Metrics (WebFlux)
- `http_server_requests_seconds_count{method,uri,status,outcome,exception}`
- `http_server_requests_seconds_sum{method,uri,status,outcome,exception}`
- `http_server_requests_seconds_max{method,uri,status,outcome,exception}`
- `http_server_requests_seconds_bucket{method,uri,status,outcome,exception,le}`
- `http_server_requests_active_seconds_active_count`
- `http_server_requests_active_seconds_duration_sum`
- `http_server_requests_active_seconds_max`

#### Process & System Metrics
- `process_cpu_usage` (gauge, 0-1 range)
- `process_uptime_seconds`
- `process_start_time_seconds`
- `process_files_open_files`
- `process_files_max_files`
- `system_cpu_usage` (gauge, 0-1 range)
- `system_cpu_count`
- `system_load_average_1m`

#### Executor Metrics
- `executor_pool_size_threads{name}`
- `executor_pool_core_threads{name}`
- `executor_pool_max_threads{name}`
- `executor_active_threads{name}`
- `executor_queued_tasks{name}`
- `executor_queue_remaining_tasks{name}`
- `executor_completed_tasks_total{name}`

#### Kafka Metrics (Spring Kafka)
- `spring_kafka_listener_seconds_count{name,exception,result}`
- `spring_kafka_listener_seconds_sum{name,exception,result}`
- `spring_kafka_listener_seconds_max{name,exception,result}`
- `spring_kafka_template_seconds_count{name,exception,result}`
- `spring_kafka_template_seconds_sum{name,exception,result}`
- `spring_kafka_template_seconds_max{name,exception,result}`

#### Spring Data Metrics
- `spring_data_repository_invocations_seconds_count{repository,method}`
- `spring_data_repository_invocations_seconds_sum{repository,method}`
- `spring_data_repository_invocations_seconds_max{repository,method}`

#### Spring Security Metrics
- `spring_security_authorizations_seconds_count{error,decision}`
- `spring_security_authorizations_seconds_sum{error,decision}`
- `spring_security_authorizations_seconds_max{error,decision}`
- `spring_security_http_secured_requests_seconds_count{error}`
- `spring_security_http_secured_requests_seconds_sum{error}`
- `spring_security_http_secured_requests_seconds_max{error}`

### Custom Business Metrics (Already Implemented in MetricsConfig.java)

#### Counters
- `yelobank_loans_applications_received_total{type="business"}`
- `yelobank_loans_approved_total{type="business"}`
- `yelobank_loans_rejected_total{type="business"}`
- `yelobank_loans_activated_total{type="business"}`
- `yelobank_kyc_passed_total{type="business"}`
- `yelobank_kyc_failed_total{type="business"}`
- `yelobank_kyc_manual_review_total{type="business"}`
- `yelobank_disbursement_success_total{type="business"}`
- `yelobank_disbursement_failure_total{type="business"}`
- `yelobank_disbursement_retried_total{type="business"}`
- `yelobank_credit_score_success_total{type="business"}`
- `yelobank_credit_score_failed_total{type="business"}`
- `yelobank_credit_score_requests_total{type="business"}`
- `yelobank_offers_generated_total{type="business"}`
- `yelobank_offers_accepted_total{type="business"}`
- `yelobank_documents_signed_total{type="business"}`
- `yelobank_repayment_schedule_generated_total{type="business"}`

#### Timers (Duration metrics)
- `yelobank_credit_score_duration_seconds_count{type="business"}`
- `yelobank_credit_score_duration_seconds_sum{type="business"}`
- `yelobank_credit_score_duration_seconds_max{type="business"}`
- `yelobank_kyc_verification_duration_seconds_count{type="business"}`
- `yelobank_kyc_verification_duration_seconds_sum{type="business"}`
- `yelobank_kyc_verification_duration_seconds_max{type="business"}`
- `yelobank_disbursement_duration_seconds_count{type="business"}`
- `yelobank_disbursement_duration_seconds_sum{type="business"}`
- `yelobank_disbursement_duration_seconds_max{type="business"}`
- `yelobank_loan_processing_duration_seconds_count{type="business"}`
- `yelobank_loan_processing_duration_seconds_sum{type="business"}`
- `yelobank_loan_processing_duration_seconds_max{type="business"}`

#### Gauges
- `yelobank_outbox_pending{type="business"}`

## Corrected Panel Queries

### SECTION 1 — SYSTEM HEALTH

#### Panel 2: Service Health Status
**Current (BROKEN)**:
```promql
sum(up{job=~"loan-processing|api-gateway"})
```

**FIXED**:
```promql
sum(up{application=~"loan-processing|api-gateway"})
```

#### Panel 3: JVM Heap Memory Used
**Current (CORRECT)**:
```promql
sum(jvm_memory_used_bytes{area="heap",application="loan-processing"})
sum(jvm_memory_max_bytes{area="heap",application="loan-processing"})
```

**FIXED**: No change needed, already correct

#### Panel 4: CPU Usage
**Current (BROKEN)**:
```promql
sum(rate(process_cpu_seconds_total{application="loan-processing"}[1m])) * 100
```

**FIXED**:
```promql
avg(process_cpu_usage{application="loan-processing"}) * 100
```

**Explanation**: `process_cpu_usage` is a gauge (0-1 range), not a counter. No need for rate().

#### Panel 5: Active DB Connections
**Current (BROKEN)**:
```promql
sum(hikaricp_connections_active{application="loan-processing"})
```

**FIXED**:
```promql
sum(hikaricp_connections_active{application="loan-processing",pool="hikariPool"})
```

**Alternative if HikariCP metrics not exposed**:
```promql
sum(executor_active_threads{application="loan-processing",name="applicationTaskExecutor"})
```

### SECTION 2 — REACTIVE METRICS

#### Panel 7: Request Throughput (RPS)
**Current (CORRECT)**:
```promql
sum(rate(http_server_requests_seconds_count{application="loan-processing"}[1m]))
```

**FIXED**: No change needed, already correct

#### Panel 8: HTTP Latency p50/p95/p99
**Current (BROKEN)**:
```promql
histogram_quantile(0.50, sum(rate(http_server_requests_seconds_bucket{application="loan-processing"}[5m])) by (le))
```

**FIXED**:
```promql
histogram_quantile(0.50, sum(rate(http_server_requests_seconds_bucket{application="loan-processing"}[5m])) by (le,method,uri))
histogram_quantile(0.95, sum(rate(http_server_requests_seconds_bucket{application="loan-processing"}[5m])) by (le,method,uri))
histogram_quantile(0.99, sum(rate(http_server_requests_seconds_bucket{application="loan-processing"}[5m])) by (le,method,uri))
```

**Explanation**: Need to group by method and uri to avoid mixing different endpoints

#### Panel 9: Concurrent Requests
**Current (BROKEN)**:
```promql
sum(http_server_requests_seconds_active{application="loan-processing"})
```

**FIXED**:
```promql
sum(http_server_requests_active_seconds_active_count{application="loan-processing"})
```

#### Panel 10: Event Processing Rate
**Current (BROKEN)**:
```promql
sum(rate(kafka_consumer_records_consumed_total{application="loan-processing"}[1m]))
```

**FIXED**:
```promql
sum(rate(spring_kafka_listener_seconds_count{application="loan-processing"}[1m]))
```

**Explanation**: Use Spring Kafka listener metrics instead of generic Kafka consumer metrics

#### Panel 11: WebFlux Thread Pool
**Current (CORRECT)**:
```promql
sum(jvm_threads_live{application="loan-processing"})
```

**FIXED**:
```promql
sum(jvm_threads_live_threads{application="loan-processing"})
```

### SECTION 3 — RELIABILITY ENGINEERING

**CRITICAL**: Resilience4j metrics are NOT currently exposed. Need to add dependency and configuration.

#### Required Changes to Enable Resilience4j Metrics

**Step 1**: Add to build.gradle.kts:
```kotlin
implementation("io.github.resilience4j:resilience4j-micrometer")
```

**Step 2**: Add to application.yml:
```yaml
management:
  metrics:
    export:
      prometheus:
        enabled: true
    tags:
      application: loan-processing
  endpoints:
    web:
      exposure:
        include: prometheus,health,info,metrics,resilience4j
```

#### Panel 13: Circuit Breaker States
**Current (BROKEN)**:
```promql
sum(resilience4j_circuitbreaker_state{application="loan-processing",state="closed"})
```

**FIXED (after enabling Resilience4j metrics)**:
```promql
sum(resilience4j_circuitbreaker_state{application="loan-processing",name="creditBureauCircuitBreaker",state="closed"})
```

#### Panel 16: Retry Count
**Current (BROKEN)**:
```promql
sum(rate(resilience4j_retry_calls{application="loan-processing",kind="retry_successful"}[1m]))
```

**FIXED (after enabling Resilience4j metrics)**:
```promql
sum(rate(resilience4j_retry_calls{application="loan-processing",name="creditBureauRetry",kind="successful"}[1m]))
```

### SECTION 4 — BUSINESS METRICS

#### Panel 20: Loan Applications/min
**Current (CORRECT)**:
```promql
sum(rate(yelobank_loans_applications_received_total[1m]))
```

**FIXED**: No change needed, already correct

#### Panel 21: Loan Status Distribution
**Current (CORRECT)**:
```promql
sum(yelobank_loans_activated_total)
sum(yelobank_loans_rejected_total)
```

**FIXED**: No change needed, already correct

#### Panel 22: KYC Pass/Fail Ratio
**Current (CORRECT)**:
```promql
sum(yelobank_kyc_passed_total) / (sum(yelobank_kyc_passed_total) + sum(yelobank_kyc_failed_total)) * 100
```

**FIXED**: No change needed, already correct

#### Panel 25: Average Credit Score
**Current (BROKEN)**:
```promql
avg(credit_score)
```

**FIXED**: This metric doesn't exist. Need to implement custom gauge or use credit score timer metrics.

**Option 1 (using timer)**:
```promql
rate(yelobank_credit_score_duration_seconds_sum{type="business"}[5m]) / rate(yelobank_credit_score_duration_seconds_count{type="business"}[5m])
```

**Option 2 (implement custom gauge)**:
Add to MetricsConfig.java:
```java
registry.gauge("yelobank_average_credit_score", creditScoreService.getAverageCreditScore());
```

#### Panel 26: Total Active Loans
**Current (CORRECT)**:
```promql
sum(yelobank_loans_activated_total)
```

**FIXED**: No change needed, already correct

### SECTION 5 — MESSAGING & DATABASE

#### Panel 28: Kafka Consumer Lag
**Current (BROKEN)**:
```promql
sum(kafka_consumer_consumer_lag{application="loan-processing"})
```

**FIXED**: This metric is not exposed by default. Use Spring Kafka listener metrics:
```promql
sum(rate(spring_kafka_listener_seconds_sum{application="loan-processing"}[1m])) / sum(rate(spring_kafka_listener_seconds_count{application="loan-processing"}[1m]))
```

**Alternative**: Use Kafka exporter (requires additional setup)

#### Panel 30: PostgreSQL Query Time
**Current (BROKEN)**:
```promql
histogram_quantile(0.95, sum(rate(hikaricp_connections_pending_seconds_bucket[5m])) by (le))
```

**FIXED**: Use Spring Data repository metrics:
```promql
histogram_quantile(0.95, sum(rate(spring_data_repository_invocations_seconds_bucket{application="loan-processing"}[5m])) by (le,repository))
```

#### Panel 31: Redis Operations/sec
**Current (BROKEN)**:
```promql
sum(rate(redis_commands_processed_total[1m]))
```

**FIXED**: This metric is not exposed by default. Use executor metrics as proxy:
```promql
sum(rate(executor_completed_tasks_total{application="loan-processing",name="taskScheduler"}[1m]))
```

**Alternative**: Use Redis exporter (requires additional setup)

#### Panel 33: Kafka Producer Rate
**Current (BROKEN)**:
```promql
sum(rate(kafka_producer_record_send_total[1m]))
```

**FIXED**: Use Spring Kafka template metrics:
```promql
sum(rate(spring_kafka_template_seconds_count{application="loan-processing"}[1m]))
```

### SECTION 6 — LOGGING & TRACEABILITY

#### Panel 35: Error Log Panel
**Current (BROKEN)**:
```logql
{application="loan-processing"} |= "ERROR"
```

**FIXED**:
```logql
{service="loan-processing",container="yelobank-loan-processing"} |= "ERROR"
```

#### Panel 36: WARN Log Panel
**Current (BROKEN)**:
```logql
{application="loan-processing"} |= "WARN"
```

**FIXED**:
```logql
{service="loan-processing",container="yelobank-loan-processing"} |= "WARN"
```

#### Panel 37: Correlation ID Tracing
**Current (BROKEN)**:
```logql
{application="loan-processing"} | line_format "{{.correlationId}} - {{.message}}"
```

**FIXED**:
```logql
{service="loan-processing",container="yelobank-loan-processing"} | line_format "{{.correlationId}} - {{.message}}"
```

#### Panel 38: End-to-End Request Visibility
**Current (BROKEN)**:
```logql
{application="loan-processing"} | line_format "{{.level}} [{{.correlationId}}] {{.logger}} - {{.message}}"
```

**FIXED**:
```logql
{service="loan-processing",container="yelobank-loan-processing"} | line_format "{{.level}} [{{.correlationId}}] {{.logger}} - {{.message}}"
```

## Metric Inspection Methodology

### 1. Inspect Prometheus Metrics via /actuator/prometheus

```bash
# Get all metrics from loan-processing service
curl -s http://localhost:8081/actuator/prometheus | head -100

# Get all metrics from api-gateway
curl -s http://localhost:8080/actuator/prometheus | head -100

# Filter for specific metric patterns
curl -s http://localhost:8081/actuator/prometheus | grep -E "^(jvm_|http_|spring_)"
```

### 2. Inspect Prometheus Metrics via Prometheus UI

Navigate to: http://localhost:9090/graph

- Use the "Graph" tab to test PromQL queries
- Use the "Metrics" tab to see all available metrics
- Check metric labels by clicking on a metric name

### 3. Inspect Metrics via Grafana Explore

Navigate to: http://localhost:3000/explore

- Select "Prometheus" datasource
- Use the "Metric" dropdown to browse available metrics
- Check label values in the "Label filter" section

### 4. Inspect Loki Labels Dynamically

```bash
# Get all available label names
curl -s "http://localhost:3100/loki/api/v1/labels"

# Get values for a specific label
curl -s "http://localhost:3100/loki/api/v1/label/container/values"
curl -s "http://localhost:3100/loki/api/v1/label/service/values"

# Query logs to see actual label structure
curl -s "http://localhost:3100/loki/api/v1/query_range?query={service=\"loan-processing\"}&start=$(date -u -d '1 hour ago' +%s)&end=$(date -u +%s)"
```

### 5. Inspect Logs via Grafana Explore

Navigate to: http://localhost:3000/explore

- Select "Loki" datasource
- Use the "Label browser" to see available labels and values
- Test LogQL queries in the query editor
- Check "Parse" button to validate query syntax

### 6. Verify Datasource Assignment

For each panel in Grafana:
1. Edit panel settings
2. Check "Query" tab
3. Verify "Datasource" dropdown shows correct datasource:
   - Prometheus for PromQL queries
   - Loki for LogQL queries
4. Verify query syntax matches datasource type

## Distinguishing Prometheus vs Loki Panels

### Prometheus Panels
- **Datasource**: Prometheus
- **Query Language**: PromQL
- **Query Patterns**:
  - Metrics: `metric_name{label="value"}`
  - Rate: `rate(metric[1m])`
  - Aggregation: `sum(metric)`, `avg(metric)`
  - Histogram quantile: `histogram_quantile(0.95, rate(bucket[5m]))`
- **Visualizations**: timeseries, stat, gauge, bargauge, heatmap

### Loki Panels
- **Datasource**: Loki
- **Query Language**: LogQL
- **Query Patterns**:
  - Label selector: `{label="value"}`
  - Text filter: `|= "text"`
  - Regex filter: `|~ "regex"`
  - Line format: `| line_format "template"`
  - Label extraction: `| label_format pattern`
- **Visualizations**: logs, table

## Traffic Generation Procedures

### 1. Generate Loan Application Traffic

```bash
# Create a loan application
curl -X POST http://localhost:8080/api/v1/loans \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer <JWT_TOKEN>" \
  -d '{
    "customerId": "uuid",
    "amount": 10000,
    "termMonths": 12,
    "purpose": "personal"
  }'

# Generate multiple requests in a loop
for i in {1..100}; do
  curl -X POST http://localhost:8080/api/v1/loans \
    -H "Content-Type: application/json" \
    -H "Authorization: Bearer <JWT_TOKEN>" \
    -d '{
      "customerId": "uuid-'$i'",
      "amount": 10000,
      "termMonths": 12,
      "purpose": "personal"
    }' &
  sleep 0.1
done
```

### 2. Generate Traffic Using Apache Bench

```bash
# Install ab: brew install httpd (includes ab)
ab -n 1000 -c 10 -T application/json -p loan.json \
  -H "Authorization: Bearer <JWT_TOKEN>" \
  http://localhost:8080/api/v1/loans
```

### 3. Generate Traffic Using k6

```javascript
// loadtest.js
import http from 'k6/http';
import { check, sleep } from 'k6';

export let options = {
  vus: 10,
  duration: '30s',
};

export default function () {
  let url = 'http://localhost:8080/api/v1/loans';
  let payload = JSON.stringify({
    customerId: 'test-' + __VU,
    amount: 10000,
    termMonths: 12,
    purpose: 'personal'
  });
  let params = {
    headers: {
      'Content-Type': 'application/json',
      'Authorization': 'Bearer <JWT_TOKEN>'
    },
  };

  let res = http.post(url, payload, params);
  check(res, { 'status was 201': (r) => r.status == 201 });
  sleep(0.1);
}
```

Run with: `k6 run loadtest.js`

### 4. Test Retry and Circuit Breaker Metrics

```bash
# Trigger mock service failures
export MOCK_CREDIT_BUREAU_FAIL_RATE=1.0
export MOCK_CBS_FAIL=true
export MOCK_NOTIFICATION_FAIL_RATE=1.0

# Restart mock services with failure mode
docker compose restart mock-credit-bureau mock-core-banking mock-notification

# Generate traffic that will trigger retries and circuit breakers
for i in {1..50}; do
  curl -X POST http://localhost:8080/api/v1/loans \
    -H "Content-Type: application/json" \
    -H "Authorization: Bearer <JWT_TOKEN>" \
    -d '{
      "customerId": "test-'$i'",
      "amount": 10000,
      "termMonths": 12,
      "purpose": "personal"
    }'
  sleep 0.5
done

# Reset mock services to normal mode
docker compose restart mock-credit-bureau mock-core-banking mock-notification
```

### 5. Trigger Kafka Event Metrics

```bash
# Kafka events are triggered automatically when:
# - Loan application is created
# - Loan offer is accepted
# - Disbursement is initiated
# - KYC verification completes

# Generate loan applications to trigger Kafka events
for i in {1..20}; do
  curl -X POST http://localhost:8080/api/v1/loans \
    -H "Content-Type: application/json" \
    -H "Authorization: Bearer <JWT_TOKEN>" \
    -d '{
      "customerId": "kafka-test-'$i'",
      "amount": 10000,
      "termMonths": 12,
      "purpose": "personal"
    }'
  sleep 1
done
```

## Creating Missing Custom Metrics

### 1. Average Credit Score Gauge

Add to MetricsConfig.java:
```java
@Bean
public Gauge averageCreditScoreGauge(MeterRegistry registry, CreditScoreService creditScoreService) {
    return Gauge.builder("yelobank_average_credit_score", creditScoreService, 
            CreditScoreService::getAverageCreditScore)
        .description("Average credit score across all applications")
        .tag("type", "business")
        .register(registry);
}
```

Add to CreditScoreService:
```java
public Double getAverageCreditScore() {
    // Query database for average credit score
    return loanRepository.findAverageCreditScore()
        .defaultIfEmpty(0.0)
        .block();
}
```

Add to LoanRepository:
```java
@Query("SELECT AVG(l.creditScore) FROM Loan l WHERE l.creditScore IS NOT NULL")
Mono<Double> findAverageCreditScore();
```

### 2. Resilience4j Metrics (Already Configured in application.yml)

Verify Resilience4j metrics are enabled:
```yaml
resilience4j:
  circuitbreaker:
    configs:
      default:
        registerHealthIndicator: true
        metrics:
          enabled: true
  retry:
    configs:
      default:
        metrics:
          enabled: true
```

## Recommended Final Dashboard Structure for Defense

### Most Important Panels for Screenshots

#### 1. System Health Overview (Top Row)
- **Panel 2**: Service Health Status - Shows all services are UP
- **Panel 3**: JVM Heap Memory - Shows memory usage patterns
- **Panel 4**: CPU Usage - Shows system resource utilization
- **Panel 5**: Active DB Connections - Shows database pool usage

**Why important**: Demonstrates system stability and resource management

#### 2. Reactive Metrics (Second Row)
- **Panel 7**: Request Throughput (RPS) - Shows system capacity
- **Panel 8**: HTTP Latency p50/p95/p99 - Shows response time performance
- **Panel 9**: Concurrent Requests - Shows reactive concurrency handling

**Why important**: Demonstrates WebFlux reactive architecture benefits

#### 3. Business Metrics (Fourth Row)
- **Panel 20**: Loan Applications/min - Shows business activity
- **Panel 21**: Loan Status Distribution - Shows loan lifecycle
- **Panel 22**: KYC Pass/Fail Ratio - Shows compliance metrics
- **Panel 23**: Loan Approval Ratio - Shows business KPIs

**Why important**: Demonstrates business value and domain relevance

#### 4. Logging & Traceability (Bottom Row)
- **Panel 35**: Error Log Panel - Shows error tracking
- **Panel 37**: Correlation ID Tracing - Shows distributed tracing

**Why important**: Demonstrates observability and debugging capabilities

### Screenshot Strategy for Defense

**Slide 1: System Architecture**
- Show docker-compose.yml structure
- Explain reactive microservices architecture
- Show service dependencies

**Slide 2: Observability Stack**
- Show Prometheus + Grafana + Loki + Promtail architecture
- Explain metrics vs logs vs traces
- Show dashboard overview

**Slide 3: System Health**
- Screenshot of System Health section
- Explain JVM metrics, CPU, DB connections
- Discuss resource monitoring

**Slide 4: Reactive Performance**
- Screenshot of Reactive Metrics section
- Explain WebFlux benefits: non-blocking I/O, backpressure
- Show throughput and latency metrics

**Slide 5: Business Metrics**
- Screenshot of Business Metrics section
- Explain custom Micrometer instrumentation
- Show domain-specific metrics

**Slide 6: Distributed Tracing**
- Screenshot of Correlation ID Tracing
- Explain log aggregation with Loki
- Show end-to-end request visibility

**Slide 7: Resilience Engineering**
- Screenshot of Reliability Engineering section
- Explain Resilience4j circuit breakers and retries
- Show fault tolerance mechanisms

## Next Steps

1. **Immediate**: Apply corrected queries to dashboard JSON
2. **Enable Resilience4j metrics**: Add dependency and verify configuration
3. **Generate test traffic**: Run load tests to populate dashboard
4. **Verify all panels**: Check each panel shows data
5. **Take screenshots**: Capture key panels for defense presentation
6. **Document findings**: Update OBSERVABILITY_GUIDE.md with corrected information
