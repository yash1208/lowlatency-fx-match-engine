/**
 * 
 */
package com.example.fx.match.api;

import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.fx.match.model.Instrument;
import com.example.fx.match.model.Side;
import com.example.fx.match.service.MatchingEngineService;

/**
 * 
 */
@RestController
@RequestMapping("/api/v1")
public class OrderController {
	
	private final MatchingEngineService engineService;

	public OrderController(MatchingEngineService engineService) {
		this.engineService = engineService;
	}
	
	@PostMapping("/orders")
	public ResponseEntity placeOrder(@RequestBody OrderRequest req){
		byte instId = Instrument.fromSymbol(req.symbol());
		byte side= Side.fromString(req.side());
		long orderId = engineService.submitOrder(instId, side, req.price(), req.quantity());
		return ResponseEntity.accepted().body(Map.of("orderId", orderId, "status", "ACCEPTED"));
	}
	
	@DeleteMapping("/orders/{symbol}/{orderId}")
	public ResponseEntity cancelOrder(@PathVariable String symbol,
			@PathVariable long orderId){
		byte instId = Instrument.fromSymbol(symbol);
		engineService.cancelOrder(instId, orderId);
		return ResponseEntity.accepted().body(Map.of("orderId", orderId, "status", "CANCEL_SUBMITTED"));
	}
	
	@GetMapping("/orderbook/{symbol}")
	public ResponseEntity topOfBook(@PathVariable String symbol){
		byte instId = Instrument.fromSymbol(symbol);
		return ResponseEntity.ok(engineService.getTopOfBook(instId));
	}
}
