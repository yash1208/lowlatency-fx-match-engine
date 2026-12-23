/**
 * 
 */
package com.example.fx.match.book;

import org.agrona.collections.Long2ObjectHashMap;

import com.example.fx.match.model.Order;
import com.example.fx.match.model.PriceLevel;
import com.example.fx.match.model.Side;
import com.example.fx.match.pool.OrderPool;
import com.example.fx.match.pool.PriceLevelPool;

/**
 * 
 */
public final class OrderBook {

	private final byte instrumentId;
	private final OrderPool orderPool;
	private final PriceLevelPool priceLevelPool;
	private final Long2ObjectHashMap<Order> orderIndex;
	private final ExecutionListener listener;

	private PriceLevel bestBid; // Descending
	private PriceLevel bestAsk; // Ascending

	// Volatile top-of-book snapshot fields for safe non-blocking REST reads
	private volatile long topBidPrice;
	private volatile long topBidQty;
	private volatile long topAskPrice;
	private volatile long topAskQty;

	public OrderBook(byte instrumentId, OrderPool orderPool, PriceLevelPool priceLevelPool, int initialCapacity,
			ExecutionListener listener) {
		this.instrumentId = instrumentId;
		this.orderPool = orderPool;
		this.priceLevelPool = priceLevelPool;
		this.orderIndex = new Long2ObjectHashMap<>(initialCapacity, 0.7f);
		this.listener = listener != null ? listener : ExecutionListener.NO_OP;
	}

	public PriceLevel getBestBid() {
		return bestBid;
	}

	public PriceLevel getBestAsk() {
		return bestAsk;
	}

	public long getTopBidPrice() {
		return topBidPrice;
	}

	public long getTopBidQty() {
		return topBidQty;
	}

	public long getTopAskPrice() {
		return topAskPrice;
	}

	public long getTopAskQty() {
		return topAskQty;
	}

	public void processLimitOrder(long orderId, byte side, long price, long quantity) {
		long remainingQty = quantity;
		
		if(side == Side.BUY) {
			remainingQty = matchAggresiveBuy(orderId, price, remainingQty);
			if(remainingQty > 0) {
				postOrder(orderId, Side.BUY, price,remainingQty);
			}
		} else {
			remainingQty = matchAggresiveSell(orderId, price, remainingQty);
			if(remainingQty > 0) {
				postOrder(orderId, Side.SELL, price, remainingQty);
			}
		}
		
		publishTopOfBook();
	}

	private long matchAggresiveBuy(long takerOrderId, long maxBuyPrice, long qty) {
		while(bestAsk != null && bestAsk.price <= maxBuyPrice && qty > 0) {
			Order maker = bestAsk.head;
			while(maker != null && qty > 0) {
				long fillQty = Math.min(qty, maker.leavesQty);
				listener.onFill(instrumentId, takerOrderId, maker.orderId, bestAsk.price, fillQty);
				
				qty -= fillQty;
				maker.leavesQty -= fillQty;
				bestAsk.totalVolume -= fillQty;
				
				if(maker.leavesQty == 0) {
					Order executed = maker;
					maker = maker.next;
					bestAsk.remove(executed);
					orderIndex.remove(executed.orderId);
					orderPool.release(executed);
				}
			}
			
			if(bestAsk.isEmpty()) {
				PriceLevel empty = bestAsk;
				bestAsk = bestAsk.nextLevel;
				if(bestAsk != null) bestAsk.prevLevel = null;
				priceLevelPool.release(empty);
			}
		}
		return qty;
	}
	
	private long matchAggresiveSell(long takerOrderId, long minSellPrice, long qty) {
		while(bestBid != null && bestBid.price >= minSellPrice && qty > 0) {
			Order maker = bestBid.head;
			while(maker != null && qty > 0) {
				long fillQty = Math.min(qty, maker.leavesQty);
				listener.onFill(instrumentId, takerOrderId, maker.orderId, bestBid.price, fillQty);
				
				qty -= fillQty;
				maker.leavesQty -= fillQty;
				bestBid.totalVolume -= fillQty;
				
				if(maker.leavesQty == 0) {
					Order executed = maker;
					maker = maker.next;
					bestBid.remove(executed);
					orderIndex.remove(executed.orderId);
					orderPool.release(executed);
				}
			}
			
			if(bestBid.isEmpty()) {
				PriceLevel empty = bestBid;
				bestBid = bestBid.nextLevel;
				if(bestBid != null) bestBid.prevLevel = null;
				priceLevelPool.release(empty);
			}
		}
		return qty;
	}
	
	private void postOrder(long orderId, byte side, long price, long qty) {
		Order resting = orderPool.borrow();
		resting.orderId = orderId;
		resting.side = side;
		resting.price = price;
		resting.leavesQty = qty;
		
		if(side == Side.BUY) insertBidLevel(resting);
		else insertAskLevel(resting);
		
		orderIndex.put(orderId, resting);
	}

	private void insertBidLevel(Order order) {
		if(bestBid == null || order.price > bestBid.price) {
			PriceLevel level = priceLevelPool.borrow(order.price);
			level.append(order);
			level.nextLevel = bestBid;
			if(bestBid != null) bestBid.prevLevel = level;
			bestBid = level;
			return;
		}
		PriceLevel current = bestBid;
		while(current.nextLevel != null && current.nextLevel.price > order.price) {
			current = current.nextLevel;
		}
		if(current.price == order.price) {
			current.append(order);
		} else if(current.nextLevel != null && current.nextLevel.price == order.price) {
			current.nextLevel.append(order);
		} else {
			PriceLevel level = priceLevelPool.borrow(order.price);
			level.append(order);
			level.nextLevel = current.nextLevel;
			level.prevLevel = current;
			if(current.nextLevel != null) current.nextLevel.prevLevel = level;
			current.nextLevel = level;
		}
	}
	
	private void insertAskLevel(Order order) {
		while(bestAsk == null || order.price < bestAsk.price) {
			PriceLevel level = priceLevelPool.borrow(order.price);
			level.append(order);
			level.nextLevel = bestAsk;
			if(bestAsk != null) bestAsk.prevLevel = level;
			bestAsk = level;
			return;
		}
		PriceLevel current= bestAsk;
		while(current.nextLevel != null && current.nextLevel.price < order.price) {
			current = current.nextLevel;
		}
		if(current.price == order.price) {
			current.append(order);
		} else if(current.nextLevel != null && current.nextLevel.price == order.price) {
			current.nextLevel.append(order);
		} else {
			PriceLevel level = priceLevelPool.borrow(order.price);
			level.append(order);
			level.nextLevel = current.nextLevel;
			level.prevLevel = current;
			if(current.nextLevel != null) current.nextLevel.prevLevel = level;
			current.nextLevel = level;
		}
	}

	public boolean cancelOrder(long orderId) {
		Order order = orderIndex.remove(orderId);
		if(order == null) return false;
		
		PriceLevel level = order.level;	// O(1) direct pointer
		byte side = order.side;
		level.remove(order);
		if(level.isEmpty()) {
			removePriceLevel(side, level);
			priceLevelPool.release(level);
		}
		orderPool.release(order);
		publishTopOfBook();
		return true;
	}
	
	private void removePriceLevel(byte side, PriceLevel level) {
		if(level.prevLevel != null) {
			level.prevLevel.nextLevel = level.nextLevel;
		} else {
			if(side == Side.BUY) bestBid = level.nextLevel;
			else bestAsk = level.nextLevel;
		}
		if(level.nextLevel != null) {
			level.nextLevel.prevLevel = level.prevLevel;
		}
	}

	private void publishTopOfBook() {
		this.topBidPrice = bestBid != null ? bestBid.price : 0L;
		this.topBidQty = bestBid != null ? bestBid.totalVolume : 0L;
		this.topAskPrice = bestAsk != null ? bestAsk.price : 0L;
		this.topAskQty = bestAsk != null ? bestAsk.totalVolume : 0L;
	}
}
