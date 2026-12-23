/**
 * 
 */
package com.example.fx.match.model;

/**
 * 
 */
public final class Order {

	public long orderId;
	public long price;	// Fixed-point (10^5 scale, e.g., 1.34520 -> 134520)
	public long leavesQty;
	public byte side;
	
	// Intrusive doubly-linked list pointers + direct O(1) parent level pointer
	public Order prev;
	public Order next;
	public PriceLevel level;
	
	public void reset() {
		this.orderId= 0L;
		this.price= 0L;
		this.leavesQty= 0L;
		this.side=0;
		this.prev=null;
		this.next=null;
		this.level=null;

	}
}
