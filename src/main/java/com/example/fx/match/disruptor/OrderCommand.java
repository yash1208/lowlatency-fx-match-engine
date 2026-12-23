/**
 * 
 */
package com.example.fx.match.disruptor;

import com.lmax.disruptor.EventFactory;

/**
 * 
 */
public final class OrderCommand {
	
	public static final byte TYPE_NEW = 1;
	public static final byte TYPE_CANCEL = 2;

	public byte commandType;
	public byte instrumentId;
	public long orderId;
	public byte side;
	public long price;
	public long quantity;
	public long timestampNs;

	public void clear() {
		this.commandType = 0;
		this.instrumentId = 0;
		this.orderId = 0L;
		this.side = 0;
		this.price = 0L;
		this.quantity = 0L;
		this.timestampNs = 0L;
	}
	
	public static final EventFactory<OrderCommand> FACTORY = OrderCommand::new;
}
