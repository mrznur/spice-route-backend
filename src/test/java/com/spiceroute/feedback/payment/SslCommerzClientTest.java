package com.spiceroute.feedback.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Payment;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@org.junit.jupiter.api.extension.ExtendWith(
        org.mockito.junit.jupiter.MockitoExtension.class
)
class SslCommerzClientTest {

    private static final String STORE_ID = "test-store";
    private static final String STORE_PASSWORD = "test-password";
    private static final String TRANSACTION_ID =
            "SP1234567890123456789012345678";
    private static final String SANDBOX_URL =
            "https://sandbox.sslcommerz.com";
    private static final String LIVE_URL =
            "https://securepay.sslcommerz.com";

    private SslCommerzProperties properties;
    private MockRestServiceServer server;
    private SslCommerzClient client;

    @BeforeEach
    void setUp() {
        properties = new SslCommerzProperties();
        properties.setSandbox(true);
        properties.setStoreId(STORE_ID);
        properties.setStorePassword(STORE_PASSWORD);

        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new SslCommerzClient(builder, properties);
    }

    @Test
    void createsSandboxSessionWithRequiredFormFields() {
        Payment payment = payment();

        server.expect(requestTo(SANDBOX_URL + "/gwprocess/v4/api.php"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_FORM_URLENCODED))
                .andExpect(content().string(containsString("store_id=" + STORE_ID)))
                .andExpect(content().string(containsString("store_passwd=" + STORE_PASSWORD)))
                .andExpect(content().string(containsString("total_amount=" + "999.00")))
                .andExpect(content().string(containsString("currency=" + "BDT")))
                .andExpect(content().string(containsString("tran_id=" + TRANSACTION_ID)))
                .andExpect(content().string(containsString("cus_name=Test+Owner")))
                .andExpect(content().string(containsString("cus_email=owner%40example.com")))
                .andExpect(content().string(containsString("cus_phone=" + "01700000000")))
                .andExpect(content().string(containsString("cus_add1=12+Example+Road")))
                .andExpect(content().string(containsString("cus_city=" + "Dhaka")))
                .andExpect(content().string(containsString("cus_postcode=" + "1207")))
                .andExpect(content().string(containsString("cus_country=" + "Bangladesh")))
                .andExpect(content().string(containsString("shipping_method=" + "NO")))
                .andExpect(content().string(containsString("product_category=" + "Software")))
                .andRespond(withSuccess(
                        """
                        {
                          "status": "SUCCESS",
                          "sessionkey": "SESSION-123",
                          "GatewayPageURL": "https://sandbox.sslcommerz.com/EasyCheckOut/test"
                        }
                        """,
                        MediaType.APPLICATION_JSON
                ));

        SslCommerzSessionResponse response = client.createSession(
                payment,
                "https://api.example.com/api/payments/success",
                "https://api.example.com/api/payments/fail",
                "https://api.example.com/api/payments/cancel",
                "https://api.example.com/api/payments/ipn"
        );

        assertEquals("SUCCESS", response.status());
        assertEquals("SESSION-123", response.sessionkey());
        assertEquals(
                SANDBOX_URL + "/EasyCheckOut/test",
                response.gatewayPageUrl()
        );
        server.verify();
    }

    @Test
    void acceptsOnlyExpectedLiveGatewayHostWhenLiveModeEnabled() {
        properties.setSandbox(false);

        server.expect(requestTo(LIVE_URL + "/gwprocess/v4/api.php"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(
                        """
                        {
                          "status": "SUCCESS",
                          "GatewayPageURL": "https://securepay.sslcommerz.com/EasyCheckOut/test"
                        }
                        """,
                        MediaType.APPLICATION_JSON
                ));

        SslCommerzSessionResponse response = client.createSession(
                payment(), "https://api.example.com/success",
                "https://api.example.com/fail",
                "https://api.example.com/cancel",
                "https://api.example.com/ipn"
        );

        assertNotNull(response);
        assertEquals(
                LIVE_URL + "/EasyCheckOut/test",
                response.gatewayPageUrl()
        );
        server.verify();
    }

    @Test
    void rejectsGatewayUrlWithUnexpectedHost() {
        server.expect(requestTo(SANDBOX_URL + "/gwprocess/v4/api.php"))
                .andRespond(withSuccess(
                        """
                        {
                          "status": "SUCCESS",
                          "GatewayPageURL": "https://evil.example/checkout"
                        }
                        """,
                        MediaType.APPLICATION_JSON
                ));

        assertThrows(ApiException.class, () -> client.createSession(
                payment(), "https://api.example.com/success",
                "https://api.example.com/fail",
                "https://api.example.com/cancel",
                "https://api.example.com/ipn"
        ));

        server.verify();
    }

    @Test
    void rejectsGatewayUrlWithHttpScheme() {
        server.expect(requestTo(SANDBOX_URL + "/gwprocess/v4/api.php"))
                .andRespond(withSuccess(
                        """
                        {
                          "status": "SUCCESS",
                          "GatewayPageURL": "http://sandbox.sslcommerz.com/checkout"
                        }
                        """,
                        MediaType.APPLICATION_JSON
                ));

        assertThrows(ApiException.class, () -> client.createSession(
                payment(), "https://api.example.com/success",
                "https://api.example.com/fail",
                "https://api.example.com/cancel",
                "https://api.example.com/ipn"
        ));

        server.verify();
    }

    @Test
    void rejectsGatewayUrlContainingUserInfo() {
        server.expect(requestTo(SANDBOX_URL + "/gwprocess/v4/api.php"))
                .andRespond(withSuccess(
                        """
                        {
                          "status": "SUCCESS",
                          "GatewayPageURL": "https://user:pass@sandbox.sslcommerz.com/checkout"
                        }
                        """,
                        MediaType.APPLICATION_JSON
                ));

        assertThrows(ApiException.class, () -> client.createSession(
                payment(), "https://api.example.com/success",
                "https://api.example.com/fail",
                "https://api.example.com/cancel",
                "https://api.example.com/ipn"
        ));

        server.verify();
    }

    @Test
    void rejectsGatewayUrlWithCustomPort() {
        server.expect(requestTo(SANDBOX_URL + "/gwprocess/v4/api.php"))
                .andRespond(withSuccess(
                        """
                        {
                          "status": "SUCCESS",
                          "GatewayPageURL": "https://sandbox.sslcommerz.com:8443/checkout"
                        }
                        """,
                        MediaType.APPLICATION_JSON
                ));

        assertThrows(ApiException.class, () -> client.createSession(
                payment(), "https://api.example.com/success",
                "https://api.example.com/fail",
                "https://api.example.com/cancel",
                "https://api.example.com/ipn"
        ));

        server.verify();
    }

    @Test
    void rejectsGatewayUrlWithHostnameSuffixSpoofing() {
        server.expect(requestTo(SANDBOX_URL + "/gwprocess/v4/api.php"))
                .andRespond(withSuccess(
                        """
                        {
                          "status": "SUCCESS",
                          "GatewayPageURL": "https://attacker.sslcommerz.com/checkout"
                        }
                        """,
                        MediaType.APPLICATION_JSON
                ));

        assertThrows(ApiException.class, () -> client.createSession(
                payment(), "https://api.example.com/success",
                "https://api.example.com/fail",
                "https://api.example.com/cancel",
                "https://api.example.com/ipn"
        ));

        server.verify();
    }

    @Test
    void rejectsMalformedGatewayUrl() {
        server.expect(requestTo(SANDBOX_URL + "/gwprocess/v4/api.php"))
                .andRespond(withSuccess(
                        """
                        {
                          "status": "SUCCESS",
                          "GatewayPageURL": "not-a-valid-url"
                        }
                        """,
                        MediaType.APPLICATION_JSON
                ));

        assertThrows(ApiException.class, () -> client.createSession(
                payment(), "https://api.example.com/success",
                "https://api.example.com/fail",
                "https://api.example.com/cancel",
                "https://api.example.com/ipn"
        ));

        server.verify();
    }

    @Test
    void rejectsUnsuccessfulOrIncompleteSessionResponse() {
        server.expect(requestTo(SANDBOX_URL + "/gwprocess/v4/api.php"))
                .andRespond(withSuccess(
                        """
                        {
                          "status": "FAILED",
                          "failedreason": "Invalid store"
                        }
                        """,
                        MediaType.APPLICATION_JSON
                ));

        assertThrows(ApiException.class, () -> client.createSession(
                payment(), "https://api.example.com/success",
                "https://api.example.com/fail",
                "https://api.example.com/cancel",
                "https://api.example.com/ipn"
        ));

        server.verify();
    }

    @Test
    void queriesTransactionWithRequiredParameters() {
        server.expect(requestTo(
                        SANDBOX_URL
                                + "/validator/api/merchantTransIDvalidationAPI.php"
                                + "?tran_id=" + TRANSACTION_ID
                                + "&store_id=" + STORE_ID
                                + "&store_passwd=" + STORE_PASSWORD
                                + "&v=1&format=json"
                ))
                .andExpect(method(HttpMethod.GET))
                .andExpect(queryParam("tran_id", TRANSACTION_ID))
                .andExpect(queryParam("store_id", STORE_ID))
                .andExpect(queryParam("store_passwd", STORE_PASSWORD))
                .andExpect(queryParam("v", "1"))
                .andExpect(queryParam("format", "json"))
                .andRespond(withSuccess(
                        """
                        {
                          "APIConnect": "DONE",
                          "no_of_trans_found": 1,
                          "element": [
                            {
                              "tran_id": "SP1234567890123456789012345678",
                              "val_id": "VAL-123",
                              "status": "VALID",
                              "amount": "999.00",
                              "currency_type": "BDT",
                              "bank_tran_id": "BANK-123",
                              "risk_level": "0"
                            }
                          ]
                        }
                        """,
                        MediaType.APPLICATION_JSON
                ));

        SslCommerzTransactionQueryResponse response =
                client.queryTransaction(TRANSACTION_ID);

        assertEquals("DONE", response.apiConnect());
        assertEquals(1, response.transactionsFound());
        assertEquals(1, response.element().size());
        assertEquals("VALID", response.element().get(0).status());
        assertEquals("VAL-123", response.element().get(0).validationId());
        assertEquals("BDT", response.element().get(0).currency());
        server.verify();
    }

    @Test
    void validatesTransactionWithRequiredParameters() {
        server.expect(requestTo(
                        SANDBOX_URL
                                + "/validator/api/validationserverAPI.php"
                                + "?val_id=VAL-123"
                                + "&store_id=" + STORE_ID
                                + "&store_passwd=" + STORE_PASSWORD
                                + "&format=json"
                ))
                .andExpect(method(HttpMethod.GET))
                .andExpect(queryParam("val_id", "VAL-123"))
                .andExpect(queryParam("store_id", STORE_ID))
                .andExpect(queryParam("store_passwd", STORE_PASSWORD))
                .andExpect(queryParam("format", "json"))
                .andRespond(withSuccess(
                        """
                        {
                          "status": "VALID",
                          "tran_id": "SP1234567890123456789012345678",
                          "val_id": "VAL-123",
                          "amount": "999.00",
                          "currency": "BDT",
                          "bank_tran_id": "BANK-123",
                          "risk_level": "0"
                        }
                        """,
                        MediaType.APPLICATION_JSON
                ));

        SslCommerzValidationResponse response =
                client.validateTransaction("VAL-123");

        assertEquals("VALID", response.status());
        assertEquals(TRANSACTION_ID, response.transactionId());
        assertEquals("VAL-123", response.validationId());
        assertEquals("999.00", response.amount());
        assertEquals("BDT", response.currency());
        assertEquals("0", response.riskLevel());
        server.verify();
    }

    @Test
    void rejectsBlankTransactionAndValidationIdentifiers() {
        assertThrows(ApiException.class,
                () -> client.queryTransaction(" "));
        assertThrows(ApiException.class,
                () -> client.validateTransaction(" "));
    }

    @Test
    void rejectsRequestsWhenGatewayIsNotConfigured() {
        properties.setStoreId("");
        properties.setStorePassword("");

        assertThrows(ApiException.class,
                () -> client.queryTransaction(TRANSACTION_ID));
        assertThrows(ApiException.class,
                () -> client.validateTransaction("VAL-123"));
        assertThrows(ApiException.class, () -> client.createSession(
                payment(), "https://api.example.com/success",
                "https://api.example.com/fail",
                "https://api.example.com/cancel",
                "https://api.example.com/ipn"
        ));
    }

    @Test
    void convertsGatewayServerErrorsIntoApiExceptions() {
        server.expect(requestTo(
                        SANDBOX_URL
                                + "/validator/api/validationserverAPI.php"
                                + "?val_id=VAL-123"
                                + "&store_id=" + STORE_ID
                                + "&store_passwd=" + STORE_PASSWORD
                                + "&format=json"
                ))
                .andRespond(withServerError());

        assertThrows(ApiException.class,
                () -> client.validateTransaction("VAL-123"));

        server.verify();
    }

    private static Payment payment() {
        Payment payment = mock(Payment.class);
        org.mockito.Mockito.lenient().when(payment.getAmountBdt()).thenReturn(999L);
        org.mockito.Mockito.lenient().when(payment.getMerchantTransactionId()).thenReturn(TRANSACTION_ID);
        org.mockito.Mockito.lenient().when(payment.getCustomerName()).thenReturn("Test Owner");
        org.mockito.Mockito.lenient().when(payment.getCustomerEmail()).thenReturn("owner@example.com");
        org.mockito.Mockito.lenient().when(payment.getCustomerPhone()).thenReturn("01700000000");
        org.mockito.Mockito.lenient().when(payment.getCustomerAddress()).thenReturn("12 Example Road");
        org.mockito.Mockito.lenient().when(payment.getCustomerCity()).thenReturn("Dhaka");
        org.mockito.Mockito.lenient().when(payment.getCustomerPostalCode()).thenReturn("1207");
        org.mockito.Mockito.lenient().when(payment.getCustomerCountry()).thenReturn("Bangladesh");
        return payment;
    }
}
