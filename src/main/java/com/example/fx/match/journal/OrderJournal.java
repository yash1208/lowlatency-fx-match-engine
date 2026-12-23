/**
 * 
 */
package com.example.fx.match.journal;

import java.io.File;

import com.example.fx.match.book.OrderBook;
import com.example.fx.match.disruptor.OrderCommand;

import net.openhft.chronicle.queue.ChronicleQueue;
import net.openhft.chronicle.queue.ExcerptAppender;
import net.openhft.chronicle.queue.ExcerptTailer;
import net.openhft.chronicle.queue.impl.single.SingleChronicleQueueBuilder;

/**
 * 
 */
public final class OrderJournal implements AutoCloseable{
	
	private final ChronicleQueue queue;
	private final ExcerptAppender appender;
	
	

	public OrderJournal(String path) {
		this.queue = SingleChronicleQueueBuilder.single(new File(path)).build();
		this.appender = queue.createAppender();
	}

	public void record(OrderCommand cmd) {
		appender.writeBytes(bytes -> {
			bytes.writeByte(cmd.commandType);
			bytes.writeByte(cmd.instrumentId);
			bytes.writeLong(cmd.orderId);
			bytes.writeByte(cmd.side);
			bytes.writeLong(cmd.price);
			bytes.writeLong(cmd.quantity);
			bytes.writeLong(cmd.timestampNs);
		});
	}
	
	public long replay(OrderBook[] books) {
		ExcerptTailer tailer = queue.createTailer();
		long count = 0;
		while (true) {
			boolean hasNext = tailer.readBytes(bytes ->{
				byte type = bytes.readByte();
				byte instId = bytes.readByte();
				long orderId = bytes.readLong();
				byte side = bytes.readByte();
				long price = bytes.readLong();
				long qty = bytes.readLong();
				bytes.readLong();	//timestampNs
				
				OrderBook book = books[instId];
				if(type == OrderCommand.TYPE_NEW) {
					book.processLimitOrder(orderId, side, price, qty);
				} else if(type == OrderCommand.TYPE_CANCEL) {
					book.cancelOrder(orderId);
				}
			});
			
			if(!hasNext) break;
			count++;
		}
		return count;
	}

	@Override
	public void close() throws Exception {
		queue.close();
	}

}
