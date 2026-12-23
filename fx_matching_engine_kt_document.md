# Knowledge Transfer (KT) Document: Ultra-Low Latency FX Matching Engine

## 1. Purpose & Domain Context

### 1.1 What the System Does

This service is an institutional-grade **Foreign Exchange (FX) Limit Order Book (LOB) and Matching Engine** supporting currency pairs (`USD/SGD`, `EUR/USD`, `USD/INR`). It maintains two sorted ladders of resting liquidity per instrument:

* **Bid Ladder (Buyers):** Sorted from **highest price to lowest price**.

* **Ask Ladder (Sellers):** Sorted from **lowest price to highest price**.

When an incoming aggressive order crosses the spread ($\text{BuyPrice} \ge \text{BestAsk}$ or $\text{SellPrice} \le \text{BestBid}$), the engine matches orders using strict **Price-Time Priority (FIFO)**, emits fill events, and posts any unfilled remainder onto the book as passive liquidity.

### 1.2 Where It Fits in a Financial Architecture

In an electronic trading venue or Tier-1 bank single-dealer platform:

1. **Upstream:** FIX/Binary gateways and pre-trade risk checks validate client credit limits and forward orders.

2. **Core (This Service):** Sequences, persists (WAL), and matches orders deterministically in RAM.

3. **Downstream:** Fill events feed Market Data Publishers (top-of-book ticks) and Post-Trade Clearing/Settlement systems (e.g., ISO 20022 payment rails).

## 2. System Architecture & Threading Model

### 2.1 Control Plane vs. Data Plane

| Layer | Responsibility | Technology | Threading Model | 
| ----- | ----- | ----- | ----- | 
| **Control Plane** | HTTP ingress, health checks, config, lifecycle | Spring Boot 4 (`webmvc`, Actuator) | Multi-threaded (Tomcat worker threads) | 
| **Ingress Handoff** | Lock-free thread boundary | LMAX Disruptor `RingBuffer` | `ProducerType.MULTI` (65,536 slots) | 
| **Persistence (WAL)** | Zero-copy binary event logging | Chronicle Queue (`mmap`) | Single Disruptor consumer (`JournalingHandler`) | 
| **Matching Core** | Price-time matching & book mutation | Pure Java (`OrderBook`, Agrona) | Single Disruptor consumer (`MatchingEngineHandler`) | 

### 2.2 Strict Ordering Guarantee

In `MatchingEngineService.start()`, the Disruptor pipeline is wired sequentially:

```
disruptor.handleEventsWith(new JournalingHandler(journal))
         .then(new MatchingEngineHandler(books));

```

This guarantees **Write-Ahead-Log safety**: an order is durably written to memory-mapped storage *before* the matching engine mutates in-memory state.

## 3. Deep Dive: Core Components & Data Structures

### 3.1 Fixed-Point Arithmetic (`Order.java`)

Floating-point types (`double`, `float`) introduce rounding errors, and `BigDecimal` creates heavy heap allocations. All prices are stored as 64-bit `long` primitives scaled by $10^5$ (e.g., `1.34520` is `134520L`).

### 3.2 Zero-Allocation Object Pools (`OrderPool.java`, `PriceLevelPool.java`)

* Both `Order` and `PriceLevel` instances are pre-allocated into flat arrays at startup (`engine.max-resting-orders` and `engine.max-price-levels`).

* When an order is filled or canceled, `reset()` clears its fields and returns it to the pool.

* **Operational Risk:** If the pool capacity is exceeded, `borrow()` throws `IllegalStateException`. Size pools generously above peak expected resting order counts.

### 3.3 Intrusive Doubly-Linked Lists & $O(1)$ Cancellations (`PriceLevel.java`, `OrderBook.java`)

* `Order` embeds `prev`, `next`, and `level` pointers directly, eliminating `java.util.LinkedList$Node` allocations.

* `OrderBook` indexes active orders in Agrona's `Long2ObjectHashMap<Order>` (open-addressing primitive map, zero `Long` boxing).

* **Cancellation Flow (**$O(1)$**):**

  1. Look up `Order` in `orderIndex` by `orderId`.

  2. Jump directly to its parent `PriceLevel` via `order.level`.

  3. Unlink `order` via `prev`/`next` pointers.

  4. If the `PriceLevel` is now empty, unlink it from the ladder and return it to `PriceLevelPool`.

  5. Return `order` to `OrderPool`.

### 3.4 Lock-Free Top-of-Book Snapshots

HTTP GET requests (`/api/v1/orderbook/{symbol}`) run on Tomcat threads, while `OrderBook` is mutated on the Disruptor thread. To avoid locking the book during reads, `OrderBook` publishes four `volatile long` fields (`topBidPrice`, `topBidQty`, `topAskPrice`, `topAskQty`) at the end of every mutation via `publishTopOfBook()`.

## 4. Persistence & Crash Recovery (`OrderJournal.java`)

* **Write Path:** `JournalingHandler` calls `journal.record(cmd)`, writing 34 raw bytes (`commandType`, `instrumentId`, `orderId`, `side`, `price`, `quantity`, `timestampNs`) directly into Chronicle Queue's off-heap `mmap` buffer.

* **Recovery Path:** On application startup (`@PostConstruct`), `MatchingEngineService` calls `journal.replay(books)` *before* starting the Disruptor. Chronicle Queue reads every recorded binary command from index `0` and replays it through `OrderBook`, reconstructing the exact pre-crash state.

## 5. Configuration & Operational Runbook

### 5.1 Key Properties (`application.properties`)

| Property | Default | Tuning Notes | 
| ----- | ----- | ----- | 
| `engine.ring-buffer-size` | `65536` | **Must be a power of 2** ($2^n$) for bitwise slot indexing. | 
| `engine.max-resting-orders` | `100000` | Pre-allocated `OrderPool` size per instrument. | 
| `engine.max-price-levels` | `10000` | Pre-allocated `PriceLevelPool` size per instrument. | 
| `engine.journal-path` | `./data/fx-wal` | Directory for `.cq4` Chronicle Queue files. In production, mount on NVMe or `/dev/shm`. | 

### 5.2 JVM Flags (Java 21)

Chronicle Queue uses `sun.nio.ch` and `jdk.internal.ref` for zero-copy off-heap I/O. Always start the JVM with:

```
--add-exports=java.base/jdk.internal.ref=ALL-UNNAMED
--add-exports=java.base/sun.nio.ch=ALL-UNNAMED
--add-exports=jdk.unsupported/sun.misc=ALL-UNNAMED
--add-opens=java.base/java.lang.reflect=ALL-UNNAMED
--add-opens=java.base/java.nio=ALL-UNNAMED
--add-opens=java.base/sun.nio.ch=ALL-UNNAMED

```

For low-latency production runs, add `-XX:+UseZGC -Xms4g -Xmx4g` to eliminate heap resizing and GC stop-the-world pauses.

### 5.3 Common Troubleshooting

* **`InaccessibleObjectException` on startup:** Missing the `--add-opens` / `--add-exports` JVM flags listed above.

* **`IllegalStateException: OrderPool exhausted`:** Increase `engine.max-resting-orders` in `application.properties` or check for resting order leaks.

* **High CPU usage at idle:** Expected behavior due to `BusySpinWaitStrategy` in the Disruptor. For local dev laptops where battery/CPU matters, swap to `YieldingWaitStrategy` or `SleepingWaitStrategy`.

* **Resetting local state:** Stop the application and delete the `./data/fx-wal` directory to start with a clean order book.

## 6. Testing & Verification Strategy

1. **Functional Correctness (`OrderBookTest`):** Verifies price-time priority matching across multiple price levels, partial fills, resting remainders, and $O(1)$ cancellations.

2. **Latency Benchmarking (`OrderBookBenchmark`):** Uses JMH (`Mode.AverageTime` and `Mode.SampleTime`) with `Blackhole` sinks to prevent JIT dead-code elimination and measure $p50$, $p99$, and $p99.9$ nanosecond latencies.

3. **Allocation Profiling:** Run `async-profiler` with `-e alloc` against the benchmark to confirm `0 bytes/op` on the matching hot path.


### JMH Benchmark Results
*Environment: OpenJDK 21.0.11, `-XX:+UseZGC -Xms2g -Xmx2g`, JMH 1.37 (3 warmup × 2s, 5 measurement × 3s, 1 thread)*

| Benchmark | Mean (`avgt`) | p50 (`sample`) | p99 (`sample`) | p99.9 (`sample`) |
| :--- | :---: | :---: | :---: | :---: |
| `benchmarkInsertAndCancel` | **65.1 ns/op** | 100 ns | 300 ns | 700 ns |
| `benchmarkInsertAndImmediateMatch` | **72.8 ns/op** | 100 ns | 300 ns | 2,300 ns (2.3 µs) |
| `benchmarkPartialFillAndCancel` | **97.2 ns/op** | 200 ns | 500 ns | 4,761 ns (4.8 µs) |