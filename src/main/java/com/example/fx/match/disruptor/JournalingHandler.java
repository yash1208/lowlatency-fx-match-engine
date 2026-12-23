/**
 * 
 */
package com.example.fx.match.disruptor;

import com.example.fx.match.journal.OrderJournal;
import com.lmax.disruptor.EventHandler;

/**
 * 
 */
public final class JournalingHandler implements EventHandler<OrderCommand>{
	private final OrderJournal journal;

	public JournalingHandler(OrderJournal journal) {
		this.journal = journal;
	}


	@Override
	public void onEvent(OrderCommand event, long sequence, boolean endOfBatch) throws Exception {
		journal.record(event);
	}

}
