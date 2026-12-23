package com.spiceroute.feedback.publicapi;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.util.UriComponentsBuilder;
import java.net.URI;
import org.springframework.web.util.UriUtils;
import java.nio.charset.StandardCharsets;

@RestController
@RequestMapping("/api/public")
public class PublicOrderController {
 private final PublicOrderService service; private final String frontendBaseUrl;
 public PublicOrderController(PublicOrderService service,@Value("${app.frontend-base-url:http://localhost:3000}") String frontendBaseUrl){this.service=service;this.frontendBaseUrl=frontendBaseUrl.replaceAll("/+$","");}
 @PostMapping("/sessions/{sessionToken}/orders") @ResponseStatus(HttpStatus.CREATED)
 public OrderResponse place(@PathVariable String sessionToken,@Valid @RequestBody PlaceOrderRequest request){return service.placeOrder(sessionToken,request);}
 @GetMapping("/sessions/{sessionToken}/order")
 public OrderResponse get(@PathVariable String sessionToken){return service.getOrder(sessionToken);}
 @GetMapping("/sessions/{sessionToken}/status")
 public PublicDiningSessionStatusResponse status(@PathVariable String sessionToken){return new PublicDiningSessionStatusResponse(service.getSessionStatus(sessionToken));}
 @PostMapping("/sessions/{sessionToken}/checkout")
 public OrderCheckoutResponse checkout(@PathVariable String sessionToken,@Valid @RequestBody OrderCheckoutRequest request,@RequestHeader("Idempotency-Key") String key){return service.startCheckout(sessionToken,request,key);}
 @PostMapping("/order-payments/success") public ResponseEntity<Void> success(@RequestParam(required=false,name="tran_id") String tran,@RequestParam(required=false,name="val_id") String val){String status=service.handleCallback(tran,val);return redirect("review".equals(status)?"review":"success".equals(status)?"success":"pending",service.getPaymentQrToken(tran));}
 @PostMapping("/order-payments/ipn") public ResponseEntity<Void> ipn(@RequestParam(required=false,name="tran_id") String tran,@RequestParam(required=false,name="val_id") String val){service.handleCallback(tran,val);return ResponseEntity.ok().build();}
 @PostMapping("/order-payments/fail") public ResponseEntity<Void> fail(@RequestParam(required=false,name="tran_id") String tran){return redirect("pending",service.getPaymentQrToken(tran));}
 @PostMapping("/order-payments/cancel") public ResponseEntity<Void> cancel(@RequestParam(required=false,name="tran_id") String tran){return redirect("pending",service.getPaymentQrToken(tran));}
 private ResponseEntity<Void> redirect(String status,String qrToken){String path=qrToken==null?"/":"/f/"+UriUtils.encodePathSegment(qrToken,StandardCharsets.UTF_8);URI uri=UriComponentsBuilder.fromUriString(frontendBaseUrl).path(path).queryParam("payment",status).build().encode().toUri();return ResponseEntity.status(HttpStatus.SEE_OTHER).location(uri).build();}
}
