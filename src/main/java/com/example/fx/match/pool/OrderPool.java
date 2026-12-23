/**
 * 
 */
package com.example.fx.match.pool;

import com.example.fx.match.model.Order;

/**
 * 
 */
public final class OrderPool {

	private final Order[] pool;
	private int head;
	
	public OrderPool(int capacity) {
		this.pool = new Order[capacity];
		for(int i = 0; i < capacity; i++) {
			this.pool[i]= new Order();
		}
		this.head = capacity;
	}
	
	public Order borrow() {
		if(head == 0) {
			throw new IllegalStateException("OrderPool exhausted");
		}
		
		return pool[--head];
	}
	
	public void release(Order order) {
		order.reset();
		pool[head++] = order;
	}
	
}
