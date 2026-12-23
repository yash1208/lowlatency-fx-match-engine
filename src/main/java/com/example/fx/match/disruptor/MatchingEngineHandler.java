/**
 * 
 */
package com.example.fx.match.disruptor;

import com.example.fx.match.book.OrderBook;
import com.lmax.disruptor.EventHandler;

/**
 * 
 */
public final class MatchingEngineHandler implements EventHandler<OrderCommand>{
	private final OrderBook[] books;

	public MatchingEngineHandler(OrderBook[] books) {
		this.books = books;
	}


	@Override
	public void onEvent(OrderCommand cmd, long sequence, boolean endOfBatch) throws Exception {
		OrderBook book = books[cmd.instrumentId];
		if(cmd.commandType == OrderCommand.TYPE_NEW) {
			book.processLimitOrder(cmd.orderId, cmd.side, cmd.price, cmd.quantity);
		} else if(cmd.commandType == OrderCommand.TYPE_CANCEL) {
			book.cancelOrder(cmd.orderId);
		}
		cmd.clear();
	}

}
