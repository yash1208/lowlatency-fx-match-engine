/**
 * 
 */
package com.example.fx.match.book;

/**
 * 
 */
@FunctionalInterface
public interface ExecutionListener {
	
	void onFill(byte instrumentId, long takerOrderId, long makerOrderId, long fillPrice, long fillQty);
	
	ExecutionListener NO_OP = (inst,taker,maker,price,qty) -> {};

}
