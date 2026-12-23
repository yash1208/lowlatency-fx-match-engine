/**
 * 
 */
package com.example.fx.match.pool;

import com.example.fx.match.model.PriceLevel;

/**
 * 
 */
public final class PriceLevelPool {

	private final PriceLevel[] pool;
	private int head;
	
	public PriceLevelPool(int capacity) {
		this.pool = new PriceLevel[capacity];
		for(int i = 0; i < capacity; i++ ) {
			this.pool[i]= new PriceLevel();
		}
		this.head = capacity;
	}
	
	public PriceLevel borrow(long price) {
		if(head == 0) {
			throw new IllegalStateException("PriceLevelPool exhausted");
		}
		PriceLevel level= pool[--head];
		level.init(price);
		return level;
	}
	
	public void release(PriceLevel level) {
		level.reset();
		pool[head++] = level;
	}
	
	
}
