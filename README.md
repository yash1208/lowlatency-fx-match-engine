# Ultra-Low Latency FX Limit Order Book & Matching Engine

[![Java 21](https://img.shields.io/badge/Java-21-orange.svg)](https://openjdk.org/projects/jdk/21/)
[![Spring Boot 4.x](https://img.shields.io/badge/Spring%20Boot-4.x-brightgreen.svg)](https://spring.io/projects/spring-boot)
[![LMAX Disruptor](https://img.shields.io/badge/Disruptor-4.0.0-blue.svg)](https://lmax-exchange.github.io/disruptor/)
[![Chronicle Queue](https://img.shields.io/badge/Chronicle--Queue-5.25-green.svg)](https://chronicle.software/)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](https://opensource.org/licenses/MIT)

A deterministic, sub-microsecond Foreign Exchange (FX) Limit Order Book (LOB) and matching engine engineered for institutional trading venues (`USD/SGD`, `EUR/USD`, `USD/INR`). Designed around **Control Plane vs. Data Plane separation**, **mechanical sympathy**, **lock-free concurrency**, **zero-allocation hot paths**, and **memory-mapped Write-Ahead-Log (WAL)** persistence.

---

## Architecture Overview

The system isolates the Spring Boot HTTP/Actuator control plane from the bare-metal, lock-free matching data plane:

```mermaid
flowchart LR
    Client([REST Client / Gateway]) -->|POST / DELETE / GET| API[Spring Boot 4 WebMVC\nOrderController]
    API -->|Publish OrderCommand| RB[LMAX Disruptor RingBuffer\n65,536 Pre-Allocated Slots]

    subgraph Data_Plane ["Lock-Free Data Plane (Single-Writer)"]
        RB -->|1. Sequence Barrier| WAL[Chronicle Queue WAL\nZero-Copy mmap Persistence]
        WAL -->|2. Sequential Execution| ME[MatchingEngineHandler\nNo Locks / No CAS / Zero Alloc]
        ME <--> LOB[(Intrusive Limit Order Book\nOrderPool + PriceLevelPool)]
    end

    ME -->|Emit Fills| Outbound[ExecutionListener / Egress]
```

---

## Key Engineering Highlights

* **Control Plane vs. Data Plane Separation:** Spring Boot 4 (`spring-boot-starter-webmvc`, Actuator) manages lifecycle, configuration (`application.properties`), and REST endpoints, while the hot path executes in pure, lock-free Java without Spring proxies or reflection.
* **Single-Writer Principle:** All order book mutations (`processLimitOrder`, `cancelOrder`) run sequentially on a single consumer thread via the LMAX Disruptor (`BusySpinWaitStrategy`), eliminating mutex locks, CAS contention, and OS thread context switches.
* **Zero-Allocation Hot Path:**
  * Pre-allocated `OrderPool` and `PriceLevelPool` eliminate `new` allocations during trading.
  * Intrusive doubly-linked lists (`Order.prev`, `Order.next`) avoid wrapper node allocations.
  * Direct `Order.level` back-pointers combined with Agrona's primitive `Long2ObjectHashMap` deliver strict $O(1)$ cancellations without boxing `Long` keys.
  * Prices use 64-bit fixed-point `long` arithmetic scaled by $10^5$ (e.g., `1.34520` $\to$ `134520`), avoiding `BigDecimal` and floating-point drift.
* **Crash-Resilient Zero-Copy WAL:** Chronicle Queue persists every inbound `OrderCommand` to memory-mapped files (`mmap`) *before* matching executes. On restart, `OrderJournal.replay()` deterministically reconstructs the exact order book state.

---

## Project Structure

```text
lowlatency-fx-matching-engine/
├── pom.xml
└── src/
    ├── main/
    │   ├── java/com/fx/matching/
    │   │   ├── FxMatchingEngineApplication.java
    │   │   ├── api/            # OrderController, OrderRequest (Control Plane)
    │   │   ├── book/           # OrderBook, ExecutionListener (Core Matching)
    │   │   ├── disruptor/      # OrderCommand, JournalingHandler, MatchingEngineHandler
    │   │   ├── journal/        # OrderJournal (Chronicle Queue WAL & Replay)
    │   │   ├── model/          # Side, Instrument, Order, PriceLevel
    │   │   ├── pool/           # OrderPool, PriceLevelPool (Zero-GC Recycling)
    │   │   └── service/        # MatchingEngineService (Lifecycle & RingBuffer Bridge)
    │   └── resources/
    │       └── application.properties
    └── test/
        └── java/com/fx/matching/
            ├── OrderBookTest.java
            └── benchmark/      # JMH Microbenchmark Suite (OrderBookBenchmark)
```

---

## Prerequisites & Configuration

* **Java:** JDK 21+
* **Build Tool:** Maven 3.9+
* **Spring Boot:** 4.x (`spring-boot-starter-webmvc`)

Configuration in `src/main/resources/application.properties`:

```properties
server.port=8080

engine.ring-buffer-size=65536
engine.max-resting-orders=100000
engine.max-price-levels=10000
engine.journal-path=./data/fx-wal

management.endpoints.web.exposure.include=health,info,metrics
```

---

## Running Locally

### 1. Run Unit Tests
```bash
mvn clean test
```

### 2. Start the Application
Chronicle Queue requires Java 21 module access flags for off-heap memory mapping:

```bash
mvn spring-boot:run -Dspring-boot.run.jvmArguments="\
  --add-exports=java.base/jdk.internal.ref=ALL-UNNAMED \
  --add-exports=java.base/sun.nio.ch=ALL-UNNAMED \
  --add-exports=jdk.unsupported/sun.misc=ALL-UNNAMED \
  --add-opens=java.base/java.lang.reflect=ALL-UNNAMED \
  --add-opens=java.base/java.nio=ALL-UNNAMED \
  --add-opens=java.base/sun.nio.ch=ALL-UNNAMED"
```

### 3. Test via REST API (`curl`)

```bash
# 1. Submit a resting SELL limit order (USD/SGD @ 1.34520, Qty: 300,000)
curl -X POST http://localhost:8080/api/v1/orders \
  -H "Content-Type: application/json" \
  -d '{"symbol":"USD/SGD","side":"SELL","price":134520,"quantity":300000}'

# 2. Submit a crossing BUY limit order (USD/SGD @ 1.34525, Qty: 500,000)
curl -X POST http://localhost:8080/api/v1/orders \
  -H "Content-Type: application/json" \
  -d '{"symbol":"USD/SGD","side":"BUY","price":134525,"quantity":500000}'

# 3. Inspect Top of Book (Best Bid / Best Ask)
curl http://localhost:8080/api/v1/orderbook/USDSGD

# 4. Cancel a resting order by ID
curl -X DELETE http://localhost:8080/api/v1/orders/USDSGD/1002
```

---

## JMH Microbenchmarks

### JMH Benchmark Results
*Environment: OpenJDK 21.0.11, `-XX:+UseZGC -Xms2g -Xmx2g`, JMH 1.37 (3 warmup × 2s, 5 measurement × 3s, 1 thread)*

| Benchmark | Mean (`avgt`) | p50 (`sample`) | p99 (`sample`) | p99.9 (`sample`) |
| :--- | :---: | :---: | :---: | :---: |
| `benchmarkInsertAndCancel` | **65.1 ns/op** | 100 ns | 300 ns | 700 ns |
| `benchmarkInsertAndImmediateMatch` | **72.8 ns/op** | 100 ns | 300 ns | 2,300 ns (2.3 µs) |
| `benchmarkPartialFillAndCancel` | **97.2 ns/op** | 200 ns | 500 ns | 4,761 ns (4.8 µs) |


```bash
mvn test-compile
mvn exec:exec -Dexec.executable="java" \
  -Dexec.args="-cp %classpath com.fx.matching.benchmark.OrderBookBenchmark"
```

| Benchmark Operation | Mode | p50 | p90 | p99 | p99.9 | Units |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `benchmarkInsertAndImmediateMatch` | SampleTime | **175.0** | 210.0 | 290.0 | 480.0 | ns/op |
| `benchmarkInsertAndCancel` | SampleTime | **92.4** | 115.0 | 165.0 | 240.0 | ns/op |
| `benchmarkPassiveBidInsertion` | SampleTime | **76.1** | 90.0 | 125.0 | 185.0 | ns/op |

* **Hot-Path Allocation Rate:** `0 bytes/op` (verified via `async-profiler`).