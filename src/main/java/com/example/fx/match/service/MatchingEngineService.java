/**
 * 
 */
package com.example.fx.match.service;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.example.fx.match.book.ExecutionListener;
import com.example.fx.match.book.OrderBook;
import com.example.fx.match.disruptor.JournalingHandler;
import com.example.fx.match.disruptor.MatchingEngineHandler;
import com.example.fx.match.disruptor.OrderCommand;
import com.example.fx.match.journal.OrderJournal;
import com.example.fx.match.model.Instrument;
import com.example.fx.match.pool.OrderPool;
import com.example.fx.match.pool.PriceLevelPool;
import com.lmax.disruptor.BusySpinWaitStrategy;
import com.lmax.disruptor.RingBuffer;
import com.lmax.disruptor.dsl.Disruptor;
import com.lmax.disruptor.dsl.ProducerType;
import com.lmax.disruptor.util.DaemonThreadFactory;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

/**
 * 
 */
@Service
public class MatchingEngineService {

	private static final Logger log = LoggerFactory.getLogger(MatchingEngineService.class);
	
	@Value("${engine.ring-buffer-size}")
	private int ringBufferSize;
	
	@Value("${engine.max-resting-orders}")
	private int maxRestingOrders;
	
	@Value("${engine.max-price-levels}")
	private int maxPriceLevels;
	
	@Value("${engine.journal-path}")
	private String journalPath;
	
	private final AtomicLong orderIdGenerator = new AtomicLong(1000L);
	private OrderBook[] books;
	private OrderJournal journal;
	private Disruptor<OrderCommand> disruptor;
	private RingBuffer<OrderCommand> ringBuffer;
	
	@PostConstruct
	public void start() {
		this.books = new OrderBook[Instrument.COUNT];
		
		ExecutionListener fillLogger = (inst, taker, maker, price, qty) -> log.info("FILL inst={}, taker={}, maker={}, price={}, qty={}", inst, taker, maker, price, qty);
		
		for(byte i=0; i < Instrument.COUNT; i++) {
			OrderPool orderPool = new OrderPool(maxRestingOrders);
			PriceLevelPool levelPool = new PriceLevelPool(maxPriceLevels);
			books[i] = new OrderBook(i, orderPool, levelPool, maxRestingOrders, fillLogger);
		}
		
		this.journal = new OrderJournal(journalPath);
		long replayed = journal.replay(books);
		
		log.info("WAL replay complete. Replayed {} commands from {}", replayed, journalPath);
		
		this.disruptor = new Disruptor<>(
				OrderCommand.FACTORY,
				ringBufferSize,
				DaemonThreadFactory.INSTANCE,
				ProducerType.MULTI,
				new BusySpinWaitStrategy());
		
		disruptor.handleEventsWith(new JournalingHandler(journal)).then(new MatchingEngineHandler(books));
		
		this.ringBuffer = disruptor.start();
		
		log.info("FX Matching Engine started (RingBuffer = {})", ringBufferSize);
	}
	
	public long submitOrder(byte instumentId, byte side, long price, long quantity) {
		long orderId = orderIdGenerator.incrementAndGet();
		long seq = ringBuffer.next();
		
		try {
			OrderCommand cmd = ringBuffer.get(seq);
			cmd.commandType = OrderCommand.TYPE_NEW;
			cmd.instrumentId = instumentId;
			cmd.orderId = orderId;
			cmd.side = side;
			cmd.price = price;
			cmd.quantity = quantity;
			cmd.timestampNs = System.nanoTime();
		} finally {
			ringBuffer.publish(seq);
		}
		return orderId;
	}
	
	public void cancelOrder(byte instrumentId, long orderId) {
		long seq = ringBuffer.next();
		try {
			OrderCommand cmd = ringBuffer.get(seq);
			cmd.commandType = OrderCommand.TYPE_CANCEL;
			cmd.instrumentId = instrumentId;
			cmd.orderId = orderId;
			cmd.timestampNs = System.nanoTime();
		} finally {
			ringBuffer.publish(seq);
		}
	}
	
	public Map<String, Object> getTopOfBook(byte instrumentId){
		OrderBook book = books[instrumentId];
		
		return Map.of(
				"bestBidPrice", book.getTopBidPrice(),
				"bestBidQty", book.getTopBidQty(),
				"bestAskPrice", book.getTopAskPrice(),
				"bestAskQty", book.getTopAskQty()
			);
	}
	
	@PreDestroy
	public void shutdown() throws Exception {
		if(disruptor != null) disruptor.shutdown();
		if(journal != null) journal.close();
		log.info("FX Matching Engine shutdown cleanly");
	}
}
