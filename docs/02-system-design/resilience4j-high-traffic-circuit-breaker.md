# Fault Tolerance: Resilience4j CircuitBreaker (`checkRandom`)

> **Status (2026-12-26):** a learning experiment. The demo endpoints (`WelcomeController`) were removed, so **no endpoint uses this circuit breaker now**. The configuration is still in `application.yml`; the results below were recorded before the removal.

## Overview
To satisfy our **High Traffic** and **High Concurrency** non-functional requirements, the `checkRandom` CircuitBreaker protects the system from cascading failures when a downstream call repeatedly fails. Instead of letting threads hang or retry endlessly under heavy load, it trips open and fails fast until the service recovers.

---

## Configuration (`../../ddd-start/src/main/resources/application.yml`)

```yaml
resilience4j:
  circuitbreaker:
    instances:
      checkRandom:
        # Exposes circuit breaker state and metrics to Spring Boot Actuator (/actuator/health)
        registerHealthIndicator: true
        # Rolling window size (10 seconds, because slidingWindowType is TIME_BASED)
        slidingWindowSize: 10
        # Number of probe calls allowed in HALF_OPEN state to test if the service recovered
        permittedNumberOfCallsInHalfOpenState: 3
        # Aggregates call outcomes over a fixed time window (seconds) instead of call count
        slidingWindowType: TIME_BASED
        # Minimum calls required in the 10s window before evaluating the failure rate
        minimumNumberOfCalls: 5
        # Duration the circuit stays OPEN (blocking all calls) before moving to HALF_OPEN
        waitDurationInOpenState: 50s
        # Failure percentage threshold (50%); trips to OPEN if reached or exceeded
        failureRateThreshold: 50
        # Ring buffer capacity for recent events exposed via /actuator/circuitbreakerevents
        eventConsumerBufferSize: 10
```

---

## State Lifecycle & Transitions

```mermaid
flowchart LR
    Start((Start)) --> CLOSED["<b>CLOSED</b><br/>Normal Traffic<br/>• Window: 10s (TIME_BASED)<br/>• Min Calls: 5<br/>• Failure Threshold: >= 50%"]

    CLOSED -- ">= 5 calls in 10s<br/>AND failure rate >= 50%" --> OPEN["<b>OPEN</b><br/>Fail-Fast / Blocked<br/>• Rejects all calls immediately<br/>• Wait Duration: 50s"]

    OPEN -- "After 50s<br/>waitDurationInOpenState" --> HALF_OPEN["<b>HALF_OPEN</b><br/>Recovery Probe<br/>• Permitted Test Calls: 3<br/>• Re-evaluates 50% threshold"]

    HALF_OPEN -- "3 probe calls succeed<br/>(failure rate < 50%)" --> CLOSED
    HALF_OPEN -- "Probe calls fail<br/>(failure rate >= 50%)" --> OPEN

    style CLOSED fill:#d4edda,stroke:#28a745,stroke-width:2px,color:#000
    style OPEN fill:#f8d7da,stroke:#dc3545,stroke-width:2px,color:#000
    style HALF_OPEN fill:#fff3cd,stroke:#ffc107,stroke-width:2px,color:#000
```

| State | System Behavior | Transition Trigger |
| :--- | :--- | :--- |
| **`CLOSED`** | Normal traffic passes through. Metrics are recorded over a rolling **10s** window. | Trips to **`OPEN`** once at least **5 calls** occur in 10s and **>= 50%** fail. |
| **`OPEN`** | **Fail-fast:** All calls are blocked immediately (`CallNotPermittedException`) without hitting the backend. | Moves to **`HALF_OPEN`** automatically after **50s** (`waitDurationInOpenState`). |
| **`HALF_OPEN`** | Allows **3 probe calls** through to check if the downstream service has stabilized. | Returns to **`CLOSED`** if failure rate `< 50%`; trips back to **`OPEN`** if `>= 50%`. |

---

## Verification: Spring Boot Actuator 3 States
Monitored via `/actuator/health` and `/actuator/circuitbreakers` during testing:

### 1. Source code
![Source code](images/resilience4j-high-traffic-circuit-breaker-code.png)
### 2. `CLOSED` State (Healthy Baseline)
* **Behavior:** Calls execute normally; failure rate is below `50%` (or fewer than `5` calls recorded in the `10s` window).
![Actuator CircuitBreaker start CLOSED State](images/resilience4j-high-traffic-circuit-breaker-closed-start.png)

### 3. `OPEN` State (Threshold Breached — Fail-Fast Active)
* **Behavior:** At least `5` calls occurred within `10s` with `>= 50%` failures. Actuator reports `"state": "OPEN"` and all requests fail immediately for `50s`.
![Actuator CircuitBreaker OPEN State](images/resilience4j-high-traffic-circuit-breaker-open.png)

### 4. `HALF_OPEN` State (Recovery Testing)
* **Behavior:** After `50s` elapses, Actuator reports `"state": "HALF_OPEN"`
![Actuator CircuitBreaker HALF_OPEN State](images/resilience4j-high-traffic-circuit-breaker-half-open.png)

* Permits `3` successful calls to close the circuit.
![Actuator CircuitBreaker CLOSED State](images/resilience4j-high-traffic-circuit-breaker-closed.png)