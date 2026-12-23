/**
 * 
 */
package com.example.fx.match.model;

/**
 * 
 */
public final class PriceLevel {

	public long price;
	public long totalVolume;
	public int orderCount;
	
	public Order head;
	public Order tail;
	
	public PriceLevel prevLevel;
	public PriceLevel nextLevel;
	
	public void init(long price) {
		this.price = price;
		this.totalVolume = 0L;
		this.orderCount = 0;
		this.head = null;
		this.tail = null;
		this.prevLevel = null;
		this.nextLevel = null;
	}
	
	public void append(Order order) {
		order.level = this;
		if(tail == null) {
			head = tail = order;
			order.prev = null;
			order.next = null;
		} else {
			tail.next = order;
			order.prev = tail;
			order.next = null;
			tail = order;
		}
		
		totalVolume += order.leavesQty;
		orderCount++;
	}
	
	public void remove(Order order) {
		if(order.prev != null) order.prev.next = order.next;
		else head = order.next;
		
		if(order.next != null) order.next.prev = order.prev;
		else tail = order.prev;
		
		totalVolume -= order.leavesQty;
		orderCount--;
		order.prev = null;
		order.next = null;
		order.level = null;
	}
	
	public boolean isEmpty() {
		return head == null;
	}
	
	public void reset() {
		init(0L);
	}

}
