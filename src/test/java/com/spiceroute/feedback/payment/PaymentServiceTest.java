package com.spiceroute.feedback.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Payment;
import com.spiceroute.feedback.domain.PaymentStatus;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.security.AuthPrincipal;
import com.spiceroute.feedback.security.CurrentUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    private static final UUID RESTAURANT_ID = UUID.randomUUID();
    private static final UUID OWNER_ID = UUID.randomUUID();
    private static final AuthPrincipal OWNER = new AuthPrincipal(
            OWNER_ID, "owner@example.com", Role.OWNER, RESTAURANT_ID
    );
    private static final String TRANSACTION_ID = "SP1234567890123456789012345678";
    private static final String GATEWAY_URL =
            "https://sandbox.sslcommerz.com/EasyCheckOut/test";

    @Mock
    private PaymentWorkflowService workflow;

    @Mock
    private SslCommerzClient gateway;

    private PaymentService service;

    @BeforeEach
    void setUp() {
        service = new PaymentService(
                workflow, gateway, "https://api.spiceroute.test/"
        );
    }

    @Test
    void createsGatewaySessionForNewGrowthCheckout() {
        CheckoutRequest request = request();
        Payment payment = payment(PaymentStatus.PENDING, null);
        Payment saved = payment(PaymentStatus.PENDING, GATEWAY_URL);

        try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
            when(workflow.findIdempotentPayment(RESTAURANT_ID, "checkout-1"))
                    .thenReturn(null);
            when(workflow.findPendingPayment(RESTAURANT_ID)).thenReturn(null);
            when(workflow.prepareGrowthCheckout(
                    request, "checkout-1", OWNER, RESTAURANT_ID
            )).thenReturn(payment);

            when(gateway.createSession(
                    eq(payment),
                    eq("https://api.spiceroute.test/api/payments/success"),
                    eq("https://api.spiceroute.test/api/payments/fail"),
                    eq("https://api.spiceroute.test/api/payments/cancel"),
                    eq("https://api.spiceroute.test/api/payments/ipn")
            )).thenReturn(session());

            when(workflow.saveGatewayPageUrl(
                    TRANSACTION_ID, GATEWAY_URL
            )).thenReturn(saved);

            CheckoutResponse response =
                    service.startGrowthCheckout(request, "checkout-1");

            assertEquals(TRANSACTION_ID, response.transactionId());
            assertEquals("PENDING", response.status());
            assertEquals(GATEWAY_URL, response.gatewayPageUrl());
            verify(workflow).assertOwner(OWNER, RESTAURANT_ID);
        }
    }

    @Test
    void rejectsMissingIdempotencyKeyAfterOwnerAuthorization() {
        try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
            assertThrows(ApiException.class,
                    () -> service.startGrowthCheckout(request(), " "));

            verify(workflow).assertOwner(OWNER, RESTAURANT_ID);
            verify(workflow, never())
                    .findIdempotentPayment(any(), any());
        }
    }

    @Test
void doesNotCreateAnotherSessionWhenSameKeyHasNoGatewayRecord() {
    Payment payment = payment(PaymentStatus.PENDING, null);

    try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
        when(workflow.findIdempotentPayment(RESTAURANT_ID, "checkout-1"))
                .thenReturn(payment);
        when(gateway.queryTransaction(TRANSACTION_ID))
                .thenReturn(query("DONE", List.of()));

        ApiException exception = assertThrows(
                ApiException.class,
                () -> service.startGrowthCheckout(request(), "checkout-1")
        );

        assertEquals(HttpStatus.CONFLICT, exception.getStatus());

        verify(gateway, never())
                .createSession(any(), any(), any(), any(), any());

        verify(workflow, never())
                .saveGatewayPageUrl(any(), any());

        verify(workflow, never())
                .markGatewayFailed(any(), any());
    }
}

    @Test
    void returnsExistingGatewayUrlWhenSameKeyHasNoGatewayRecord() {
        Payment payment = payment(PaymentStatus.PENDING, GATEWAY_URL);

        try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
            when(workflow.findIdempotentPayment(RESTAURANT_ID, "checkout-1"))
                    .thenReturn(payment);
            when(gateway.queryTransaction(TRANSACTION_ID))
                    .thenReturn(query("DONE", List.of()));

            CheckoutResponse response =
                    service.startGrowthCheckout(request(), "checkout-1");

            assertEquals(GATEWAY_URL, response.gatewayPageUrl());
            assertEquals("PENDING", response.status());
            verify(gateway, never())
                    .createSession(any(), any(), any(), any(), any());
        }
    }

    @Test
    void doesNotReconcileWhenTransactionQueryIsNotComplete() {
        Payment payment = payment(PaymentStatus.PENDING, GATEWAY_URL);

        try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
            when(workflow.findIdempotentPayment(RESTAURANT_ID, "checkout-1"))
                    .thenReturn(payment);
            when(gateway.queryTransaction(TRANSACTION_ID))
                    .thenReturn(query("FAILED", List.of()));

            assertThrows(ApiException.class,
                    () -> service.startGrowthCheckout(request(), "checkout-1"));

            verify(workflow, never()).markGatewayFailed(any(), any());
        }
    }

    @Test
    void marksConfirmedFailedTransactionAsFailed() {
        Payment payment = payment(PaymentStatus.PENDING, GATEWAY_URL);
        Payment failed = payment(PaymentStatus.FAILED, GATEWAY_URL);

        try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
            when(workflow.findIdempotentPayment(RESTAURANT_ID, "checkout-1"))
                    .thenReturn(payment);
            when(gateway.queryTransaction(TRANSACTION_ID))
                    .thenReturn(query("DONE", List.of(
                            transaction(TRANSACTION_ID, "FAILED", null)
                    )));
            when(workflow.findPaymentByTransactionId(TRANSACTION_ID))
                    .thenReturn(failed);

            CheckoutResponse response =
                    service.startGrowthCheckout(request(), "checkout-1");

            assertEquals("FAILED", response.status());
            verify(workflow).markGatewayFailed(
                    TRANSACTION_ID, "FAILED"
            );
        }
    }

    @Test
    void doesNotTreatPendingGatewayStatusAsFailure() {
        Payment payment = payment(PaymentStatus.PENDING, GATEWAY_URL);

        try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
            when(workflow.findIdempotentPayment(RESTAURANT_ID, "checkout-1"))
                    .thenReturn(payment);
            when(gateway.queryTransaction(TRANSACTION_ID))
                    .thenReturn(query("DONE", List.of(
                            transaction(TRANSACTION_ID, "PENDING", null)
                    )));

            CheckoutResponse response =
                    service.startGrowthCheckout(request(), "checkout-1");

            assertEquals("PENDING", response.status());
            verify(workflow, never()).markGatewayFailed(any(), any());
        }
    }

    @Test
    void rejectsDifferentCheckoutWhilePreviousTransactionIsPending() {
        Payment payment = payment(PaymentStatus.PENDING, GATEWAY_URL);

        try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
            when(workflow.findIdempotentPayment(RESTAURANT_ID, "checkout-2"))
                    .thenReturn(null);
            when(workflow.findPendingPayment(RESTAURANT_ID))
                    .thenReturn(payment);
            when(gateway.queryTransaction(TRANSACTION_ID))
                    .thenReturn(query("DONE", List.of(
                            transaction(TRANSACTION_ID, "PENDING", null)
                    )));

            assertThrows(ApiException.class,
                    () -> service.startGrowthCheckout(request(), "checkout-2"));

            verify(workflow, never()).prepareGrowthCheckout(
                    any(), any(), any(), any()
            );
        }
    }

    @Test
    void validatesCompletedTransactionBeforeReturningSuccessfulRetry() {
        Payment payment = payment(PaymentStatus.PENDING, GATEWAY_URL);
        Payment valid = payment(PaymentStatus.VALID, GATEWAY_URL);
        SslCommerzValidationResponse validation = validatedResponse();

        try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
            when(workflow.findIdempotentPayment(RESTAURANT_ID, "checkout-1"))
                    .thenReturn(payment);
            when(gateway.queryTransaction(TRANSACTION_ID))
                    .thenReturn(query("DONE", List.of(
                            transaction(TRANSACTION_ID, "VALID", "VAL-123")
                    )));
            when(gateway.validateTransaction("VAL-123"))
                    .thenReturn(validation);
            when(workflow.finalizeValidation(
                    TRANSACTION_ID, "VAL-123", validation
            )).thenReturn("success");
            when(workflow.findPaymentByTransactionId(TRANSACTION_ID))
                    .thenReturn(valid);

            CheckoutResponse response =
                    service.startGrowthCheckout(request(), "checkout-1");

            assertEquals("VALID", response.status());
            verify(gateway).validateTransaction("VAL-123");
        }
    }

    @Test
    void recoversPendingPaymentUsingExistingGatewayCheckout() {
        UUID paymentId = UUID.randomUUID();
        Payment payment = payment(PaymentStatus.PENDING, GATEWAY_URL);
        when(payment.getId()).thenReturn(paymentId);

        try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
            when(workflow.findPaymentForRecovery(paymentId, RESTAURANT_ID))
                    .thenReturn(payment);
            when(gateway.queryTransaction(TRANSACTION_ID))
                    .thenReturn(query("DONE", List.of(
                            transaction(TRANSACTION_ID, "PENDING", null)
                    )));

            CheckoutResponse response = service.recoverPayment(paymentId);

            assertEquals(paymentId, response.paymentId());
            assertEquals("PENDING", response.status());
            assertEquals(GATEWAY_URL, response.gatewayPageUrl());
            verify(workflow).assertOwner(OWNER, RESTAURANT_ID);
            verify(gateway).queryTransaction(TRANSACTION_ID);
            verify(gateway, never())
                    .createSession(any(), any(), any(), any(), any());
        }
    }

    @Test
    void refusesToRecoverPaymentThatIsNoLongerPending() {
        UUID paymentId = UUID.randomUUID();
        Payment payment = payment(PaymentStatus.VALID, GATEWAY_URL);

        try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
            when(workflow.findPaymentForRecovery(paymentId, RESTAURANT_ID))
                    .thenReturn(payment);

            ApiException exception = assertThrows(
                    ApiException.class,
                    () -> service.recoverPayment(paymentId)
            );

            assertEquals(HttpStatus.CONFLICT, exception.getStatus());
            verify(gateway, never()).queryTransaction(any());
        }
    }

    @Test
    void recoveryMarksOnlyGatewayConfirmedFailureAsFailed() {
        UUID paymentId = UUID.randomUUID();
        Payment payment = payment(PaymentStatus.PENDING, GATEWAY_URL);
        Payment failed = payment(PaymentStatus.FAILED, GATEWAY_URL);

        try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
            when(workflow.findPaymentForRecovery(paymentId, RESTAURANT_ID))
                    .thenReturn(payment);
            when(gateway.queryTransaction(TRANSACTION_ID))
                    .thenReturn(query("DONE", List.of(
                            transaction(TRANSACTION_ID, "FAILED", null)
                    )));
            when(workflow.findPaymentByTransactionId(TRANSACTION_ID))
                    .thenReturn(failed);

            CheckoutResponse response = service.recoverPayment(paymentId);

            assertEquals("FAILED", response.status());
            verify(workflow).markGatewayFailed(TRANSACTION_ID, "FAILED");
        }
    }

    @Test
    void recognizesLowercaseValidStatusUnderTurkishDefaultLocale() {
        Payment payment = payment(PaymentStatus.PENDING, GATEWAY_URL);
        Payment valid = payment(PaymentStatus.VALID, GATEWAY_URL);
        SslCommerzValidationResponse validation = validatedResponse();
        Locale originalLocale = Locale.getDefault();

        try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            when(workflow.findIdempotentPayment(RESTAURANT_ID, "checkout-1"))
                    .thenReturn(payment);
            when(gateway.queryTransaction(TRANSACTION_ID))
                    .thenReturn(query("DONE", List.of(
                            transaction(TRANSACTION_ID, "valid", "VAL-123")
                    )));
            when(gateway.validateTransaction("VAL-123"))
                    .thenReturn(validation);
            when(workflow.finalizeValidation(
                    TRANSACTION_ID, "VAL-123", validation
            )).thenReturn("success");
            when(workflow.findPaymentByTransactionId(TRANSACTION_ID))
                    .thenReturn(valid);

            CheckoutResponse response =
                    service.startGrowthCheckout(request(), "checkout-1");

            assertEquals("VALID", response.status());
            verify(gateway).validateTransaction("VAL-123");
        } finally {
            Locale.setDefault(originalLocale);
        }
    }

    @Test
    void callbackWithMissingIdentifiersRemainsPending() {
        assertEquals("pending", service.verifyCallback(" ", "VAL-123"));

        verify(gateway, never()).validateTransaction(any());
        verify(workflow, never()).finalizeValidation(any(), any(), any());
    }

    @Test
    void callbackValidatesWithGatewayBeforeFinalizingPayment() {
        SslCommerzValidationResponse validation = validatedResponse();

        when(gateway.validateTransaction("VAL-123")).thenReturn(validation);
        when(workflow.finalizeValidation(
                TRANSACTION_ID, "VAL-123", validation
        )).thenReturn("success");

        assertEquals(
                "success",
                service.verifyCallback(TRANSACTION_ID, "VAL-123")
        );

        verify(gateway).validateTransaction("VAL-123");
        verify(workflow).finalizeValidation(
                TRANSACTION_ID, "VAL-123", validation
        );
    }

    private MockedStatic<CurrentUser> mockCurrentUser() {
        MockedStatic<CurrentUser> currentUser =
                mockStatic(CurrentUser.class);
        currentUser.when(CurrentUser::get).thenReturn(OWNER);
        currentUser.when(CurrentUser::restaurantId).thenReturn(RESTAURANT_ID);
        return currentUser;
    }

    private static CheckoutRequest request() {
        return new CheckoutRequest(
                "01700000000",
                "12 Example Road",
                "Dhaka",
                "1207",
                "Bangladesh"
        );
    }

    private static Payment payment(
            PaymentStatus status,
            String gatewayUrl
    ) {
        Payment payment = mock(Payment.class);
        lenient().when(payment.getId()).thenReturn(UUID.randomUUID());
        lenient().when(payment.getMerchantTransactionId()).thenReturn(TRANSACTION_ID);
        lenient().when(payment.getAmountBdt()).thenReturn(999L);
        lenient().when(payment.getCurrency()).thenReturn("BDT");
        lenient().when(payment.getStatus()).thenReturn(status);
        lenient().when(payment.getGatewayPageUrl()).thenReturn(gatewayUrl);
        return payment;
    }

    private static SslCommerzSessionResponse session() {
        return new SslCommerzSessionResponse(
                "SUCCESS", null, "SESSION-123", GATEWAY_URL
        );
    }

    private static SslCommerzTransactionQueryResponse query(
            String apiConnect,
            List<SslCommerzTransactionRecord> records
    ) {
        return new SslCommerzTransactionQueryResponse(
                apiConnect, records.size(), records
        );
    }

    private static SslCommerzTransactionRecord transaction(
            String transactionId,
            String status,
            String validationId
    ) {
        return new SslCommerzTransactionRecord(
                transactionId,
                validationId,
                status,
                "999.00",
                "BDT",
                "BANK-123",
                "0",
                null
        );
    }

    private static SslCommerzValidationResponse validatedResponse() {
        return new SslCommerzValidationResponse(
                "VALID",
                TRANSACTION_ID,
                "VAL-123",
                "999.00",
                "BDT",
                "BANK-123",
                null,
                null,
                null,
                null,
                null,
                "0",
                null
        );
    }
}
