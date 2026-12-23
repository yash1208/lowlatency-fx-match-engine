/**
 * 
 */
package com.example.fx.match.model;

/**
 * 
 */
public final class Side {

	public static final byte BUY= 1;
	public static final byte SELL= 2;
	
	private Side() {}
	
	public static byte fromString(String value) {
		if("BUY".equalsIgnoreCase(value)) return BUY;
		if("SELL".equalsIgnoreCase(value)) return SELL;
		
		throw new IllegalArgumentException("Unsupported side: "+value);
	}
	
	
}
