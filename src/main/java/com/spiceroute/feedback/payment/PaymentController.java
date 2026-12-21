package com.spiceroute.feedback.payment;

import java.net.URI;
import java.util.UUID;

import jakarta.validation.Valid;

import com.spiceroute.feedback.security.CurrentUser;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;

@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    private final PaymentService service;
    private final String frontendBaseUrl;

    public PaymentController(
            PaymentService service,
            @Value("${app.frontend-base-url:http://localhost:3000}") String frontendBaseUrl
    ) {
        this.service = service;
        this.frontendBaseUrl = frontendBaseUrl.replaceAll("/+$", "");
    }

    @PostMapping("/checkout/growth")
    @PreAuthorize("hasRole('OWNER')")
    public CheckoutResponse startGrowthCheckout(
            @Valid @RequestBody CheckoutRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey
    ) {
        return service.startGrowthCheckout(request, idempotencyKey);
    }

    @PostMapping("/{paymentId}/recover")
    @PreAuthorize("hasRole('OWNER')")
    public CheckoutResponse recoverPayment(
            @PathVariable UUID paymentId
    ) {
        return service.recoverPayment(paymentId);
    }

    @GetMapping("/me")
    @PreAuthorize("hasRole('OWNER')")
    public PaymentHistoryPageResponse getMyPaymentHistory(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return service.getMyPaymentHistory(
                CurrentUser.restaurantId(),
                page,
                size
        );
    }

    @PostMapping("/success")
    public ResponseEntity<Void> success(
            @RequestParam(value = "tran_id", required = false) String transactionId,
            @RequestParam(value = "val_id", required = false) String validationId
    ) {
        String result = service.verifyCallback(transactionId, validationId);
        return redirectToDashboard(result);
    }

    @PostMapping("/ipn")
    public ResponseEntity<Void> ipn(
            @RequestParam(value = "tran_id", required = false) String transactionId,
            @RequestParam(value = "val_id", required = false) String validationId
    ) {
        service.verifyCallback(transactionId, validationId);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/fail")
    public ResponseEntity<Void> fail() {
        // A browser return is not authoritative payment evidence.
        return redirectToDashboard("pending");
    }

    @PostMapping("/cancel")
    public ResponseEntity<Void> cancel() {
        // Do not mark a payment cancelled based only on a browser redirect.
        return redirectToDashboard("pending");
    }

    private ResponseEntity<Void> redirectToDashboard(String result) {
        URI location = UriComponentsBuilder
                .fromUriString(frontendBaseUrl)
                .path("/dashboard")
                .queryParam("payment", result)
                .build()
                .encode()
                .toUri();

        HttpHeaders headers = new HttpHeaders();
        headers.setLocation(location);

        return new ResponseEntity<>(headers, HttpStatus.SEE_OTHER);
    }
}
