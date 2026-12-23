/**
 * 
 */
package com.example.fx.match.book;

import com.example.fx.match.book.OrderBook;
import com.example.fx.match.model.Instrument;
import com.example.fx.match.model.Side;
import com.example.fx.match.pool.OrderPool;
import com.example.fx.match.pool.PriceLevelPool;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class OrderBookTest {

    @Test
    void shouldMatchPriceTimePriorityAndRestRemainder() {
        AtomicLong totalFilled = new AtomicLong();
        OrderBook book = new OrderBook(
                Instrument.USD_INR,
                new OrderPool(1000),
                new PriceLevelPool(100),
                1000,
                (inst, taker, maker, price, qty) -> totalFilled.addAndGet(qty)
        );

        // Resting Asks at 1.34520 (134520) and 1.34530 (134530)
        book.processLimitOrder(101L, Side.SELL, 134520L, 300_000L);
        book.processLimitOrder(102L, Side.SELL, 134520L, 200_000L);
        book.processLimitOrder(103L, Side.SELL, 134530L, 500_000L);

        // Aggressive Buy for 600,000 up to 1.34525 (134525)
        book.processLimitOrder(201L, Side.BUY, 134525L, 600_000L);

        assertEquals(500_000L, totalFilled.get());
        assertEquals(134525L, book.getTopBidPrice());
        assertEquals(100_000L, book.getTopBidQty());
        assertEquals(134530L, book.getTopAskPrice());
        assertEquals(500_000L, book.getTopAskQty());

        // O(1) Cancel resting remainder
        assertTrue(book.cancelOrder(201L));
        assertEquals(0L, book.getTopBidPrice());
    }
}