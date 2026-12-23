/**
 * 
 */
package com.example.fx.match.model;

/**
 * 
 */
public final class Instrument {

	private Instrument() {}
	
	public static final byte USD_INR=0;
	public static final byte EUR_USD=1;
	public static final byte USD_SGD=2;
	public static final int COUNT=3;
	
	public static byte fromSymbol(String symbol) {
		if("USD/INR".equalsIgnoreCase(symbol) || "USDINR".equalsIgnoreCase(symbol)) return USD_INR;
		if("EUR/USD".equalsIgnoreCase(symbol) || "EURUSD".equalsIgnoreCase(symbol)) return EUR_USD;
		if("USD/SGD".equalsIgnoreCase(symbol) || "USDSGD".equalsIgnoreCase(symbol)) return USD_SGD;
		throw new IllegalArgumentException("Unsupported instrument: " +symbol);
	}
	
	

}
