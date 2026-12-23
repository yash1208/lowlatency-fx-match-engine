/**
 * 
 */
package com.example.fx.match.benchmark;

import com.example.fx.match.book.ExecutionListener;
import com.example.fx.match.book.OrderBook;
import com.example.fx.match.model.Instrument;
import com.example.fx.match.model.Side;
import com.example.fx.match.pool.OrderPool;
import com.example.fx.match.pool.PriceLevelPool;
import org.openjdk.jmh.annotations.*;
import org.openjdk.jmh.infra.Blackhole;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.RunnerException;
import org.openjdk.jmh.runner.options.Options;
import org.openjdk.jmh.runner.options.OptionsBuilder;

import java.util.concurrent.TimeUnit;

@BenchmarkMode({Mode.AverageTime, Mode.SampleTime})
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 2, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 3, timeUnit = TimeUnit.SECONDS)
@Fork(value = 1, jvmArgs = {
        "-XX:+UseZGC",
        "-Xms2g",
        "-Xmx2g"
})
@State(Scope.Thread)
public class OrderBookBenchmark {

    private static final int ORDER_POOL_CAPACITY = 200_000;
    private static final int LEVEL_POOL_CAPACITY = 10_000;
    private static final long BASE_PRICE = 134_500L; // Scaled fixed-point price for USD/SGD

    private OrderBook orderBook;
    private long orderIdSequence;

    @Setup(Level.Iteration)
    public void setupIteration() {
        OrderPool orderPool = new OrderPool(ORDER_POOL_CAPACITY);
        PriceLevelPool priceLevelPool = new PriceLevelPool(LEVEL_POOL_CAPACITY);

        // Uses NO_OP listener so logging does not distort nanosecond measurements
        orderBook = new OrderBook(
                Instrument.USD_SGD,
                orderPool,
                priceLevelPool,
                ORDER_POOL_CAPACITY,
                ExecutionListener.NO_OP
        );
        orderIdSequence = 1_000_000L;

        // Seed 10 passive ask levels above the spread to simulate a realistic book depth
        for (int i = 0; i < 10; i++) {
            long askPrice = BASE_PRICE + 10 + i;
            for (int j = 0; j < 5; j++) {
                orderBook.processLimitOrder(++orderIdSequence, Side.SELL, askPrice, 50_000L);
            }
        }
    }

    /**
     * Measures full matching cycle:
     * Posts a passive Sell order and immediately crosses it with an aggressive Buy order.
     * Net resting orders = 0 (safe for multi-million op iterations without exhausting OrderPool).
     */
    @Benchmark
    public void benchmarkInsertAndImmediateMatch(Blackhole bh) {
        long makerId = ++orderIdSequence;
        long takerId = ++orderIdSequence;

        orderBook.processLimitOrder(makerId, Side.SELL, BASE_PRICE, 10_000L);
        orderBook.processLimitOrder(takerId, Side.BUY, BASE_PRICE, 10_000L);

        bh.consume(orderBook.getBestBid());
        bh.consume(orderBook.getBestAsk());
    }

    /**
     * Measures passive insertion + O(1) cancellation via primitive map and intrusive pointers.
     * Net resting orders = 0.
     */
    @Benchmark
    public void benchmarkInsertAndCancel(Blackhole bh) {
        long currentId = ++orderIdSequence;
        long restingBidPrice = BASE_PRICE - (currentId % 20) - 1;

        orderBook.processLimitOrder(currentId, Side.BUY, restingBidPrice, 5_000L);
        boolean cancelled = orderBook.cancelOrder(currentId);

        bh.consume(cancelled);
    }

    /**
     * Measures partial fill followed by cancellation of the remaining resting order.
     * Net resting orders = 0.
     */
    @Benchmark
    public void benchmarkPartialFillAndCancel(Blackhole bh) {
        long makerId = ++orderIdSequence;
        long takerId = ++orderIdSequence;

        orderBook.processLimitOrder(makerId, Side.SELL, BASE_PRICE, 20_000L);
        orderBook.processLimitOrder(takerId, Side.BUY, BASE_PRICE, 10_000L);
        boolean cancelled = orderBook.cancelOrder(makerId);

        bh.consume(cancelled);
    }

    public static void main(String[] args) throws RunnerException {
        Options opt = new OptionsBuilder()
                .include(OrderBookBenchmark.class.getSimpleName())
                .shouldDoGC(true)
                .build();

        new Runner(opt).run();
    }
}