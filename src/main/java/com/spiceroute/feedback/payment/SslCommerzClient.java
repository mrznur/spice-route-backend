
package com.spiceroute.feedback.payment;

import java.math.BigDecimal;
import java.net.URI;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Payment;
import com.spiceroute.feedback.domain.OrderPayment;

@Component
public class SslCommerzClient {

    private static final Logger log =
            LoggerFactory.getLogger(SslCommerzClient.class);

    private final RestClient restClient;
    private final SslCommerzProperties properties;

    public SslCommerzClient(
            RestClient.Builder restClientBuilder,
            SslCommerzProperties properties
    ) {
        this.restClient = restClientBuilder.build();
        this.properties = properties;
    }

    public SslCommerzSessionResponse createSession(
            Payment payment,
            String successUrl,
            String failUrl,
            String cancelUrl,
            String ipnUrl
    ) {
        requireConfiguration();

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();

        form.add("store_id", properties.getStoreId());
        form.add("store_passwd", properties.getStorePassword());
        form.add("total_amount", BigDecimal.valueOf(payment.getAmountBdt())
                .setScale(2)
                .toPlainString());
        form.add("currency", "BDT");
        form.add("tran_id", payment.getMerchantTransactionId());

        form.add("success_url", successUrl);
        form.add("fail_url", failUrl);
        form.add("cancel_url", cancelUrl);
        form.add("ipn_url", ipnUrl);

        form.add("cus_name", payment.getCustomerName());
        form.add("cus_email", payment.getCustomerEmail());
        form.add("cus_phone", payment.getCustomerPhone());
        form.add("cus_add1", payment.getCustomerAddress());
        form.add("cus_city", payment.getCustomerCity());
        form.add("cus_postcode", payment.getCustomerPostalCode());
        form.add("cus_country", payment.getCustomerCountry());

        form.add("shipping_method", "NO");
        form.add("product_name", "SpiceRoute Growth Monthly Subscription");
        form.add("product_category", "Software");
        form.add("product_profile", "general");

        try {
            SslCommerzSessionResponse response = restClient.post()
                    .uri(properties.getSessionApiUrl())
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(form)
                    .retrieve()
                    .body(SslCommerzSessionResponse.class);

            if (response == null
                    || !"SUCCESS".equalsIgnoreCase(response.status())
                    || response.gatewayPageUrl() == null
                    || response.gatewayPageUrl().isBlank()) {

                log.error(
                        "SSLCommerz session initialization returned an unsuccessful or empty response."
                );

                throw new ApiException(
                        HttpStatus.BAD_GATEWAY,
                        "SSLCommerz could not initialize the payment session."
                );
            }

            validateGatewayPageUrl(response.gatewayPageUrl());

            return response;

        } catch (RestClientException exception) {
            logGatewayFailure("session initialization", exception);

            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "Unable to connect to the payment gateway."
            );
        }
    }

    public SslCommerzSessionResponse createOrderSession(OrderPayment payment, String successUrl, String failUrl, String cancelUrl, String ipnUrl) {
        requireConfiguration();
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("store_id", properties.getStoreId());
        form.add("store_passwd", properties.getStorePassword());
        form.add("total_amount", payment.getAmountBdt().setScale(2).toPlainString());
        form.add("currency", "BDT");
        form.add("tran_id", payment.getMerchantTransactionId());
        form.add("success_url", successUrl); form.add("fail_url", failUrl);
        form.add("cancel_url", cancelUrl); form.add("ipn_url", ipnUrl);
        form.add("cus_name", payment.getCustomerName()); form.add("cus_email", payment.getCustomerEmail());
        form.add("cus_phone", payment.getCustomerPhone()); form.add("cus_add1", payment.getCustomerAddress());
        form.add("cus_city", payment.getCustomerCity()); form.add("cus_postcode", payment.getCustomerPostalCode());
        form.add("cus_country", "Bangladesh"); form.add("shipping_method", "NO");
        form.add("product_name", "Restaurant food order"); form.add("product_category", "Food");
        form.add("product_profile", "general");
        try {
            SslCommerzSessionResponse response = restClient.post().uri(properties.getSessionApiUrl())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).accept(MediaType.APPLICATION_JSON)
                .body(form).retrieve().body(SslCommerzSessionResponse.class);
            if (response == null || !"SUCCESS".equalsIgnoreCase(response.status()) || response.gatewayPageUrl() == null || response.gatewayPageUrl().isBlank())
                throw new ApiException(HttpStatus.BAD_GATEWAY, "SSLCommerz could not initialize the order payment.");
            validateGatewayPageUrl(response.gatewayPageUrl()); return response;
        } catch (RestClientException exception) {
            logGatewayFailure("order payment session initialization", exception);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Unable to connect to the payment gateway.");
        }
    }
    public SslCommerzTransactionQueryResponse queryTransaction(
            String transactionId
    ) {
        requireConfiguration();

        if (transactionId == null || transactionId.isBlank()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "A merchant transaction ID is required."
            );
        }

        URI uri = UriComponentsBuilder
                .fromUriString(properties.getTransactionQueryApiUrl())
                .queryParam("tran_id", transactionId)
                .queryParam("store_id", properties.getStoreId())
                .queryParam("store_passwd", properties.getStorePassword())
                .queryParam("v", "1")
                .queryParam("format", "json")
                .build()
                .encode()
                .toUri();

        try {
            SslCommerzTransactionQueryResponse response = restClient.get()
                    .uri(uri)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(SslCommerzTransactionQueryResponse.class);

            if (response == null) {
                log.error(
                        "SSLCommerz transaction query returned an empty response."
                );

                throw new ApiException(
                        HttpStatus.BAD_GATEWAY,
                        "SSLCommerz returned an empty transaction-query response."
                );
            }

            return response;

        } catch (RestClientException exception) {
            logGatewayFailure("transaction status query", exception);

            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "Unable to query the transaction status with SSLCommerz."
            );
        }
    }

    public SslCommerzValidationResponse validateTransaction(
            String validationId
    ) {
        requireConfiguration();

        if (validationId == null || validationId.isBlank()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "A payment validation ID is required."
            );
        }

        URI uri = UriComponentsBuilder
                .fromUriString(properties.getValidationApiUrl())
                .queryParam("val_id", validationId)
                .queryParam("store_id", properties.getStoreId())
                .queryParam("store_passwd", properties.getStorePassword())
                .queryParam("format", "json")
                .build()
                .encode()
                .toUri();

        try {
            SslCommerzValidationResponse response = restClient.get()
                    .uri(uri)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(SslCommerzValidationResponse.class);

            if (response == null) {
                log.error(
                        "SSLCommerz payment validation returned an empty response."
                );

                throw new ApiException(
                        HttpStatus.BAD_GATEWAY,
                        "The payment gateway returned an empty validation response."
                );
            }

            return response;

        } catch (RestClientException exception) {
            logGatewayFailure("payment validation", exception);

            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "Unable to validate the payment with SSLCommerz."
            );
        }
    }

    private void logGatewayFailure(
            String operation,
            RestClientException exception
    ) {
        if (exception instanceof RestClientResponseException responseException) {
            log.error(
                    "SSLCommerz {} failed. HTTP status: {}",
                    operation,
                    responseException.getStatusCode().value()
            );
            return;
        }

        Throwable cause = exception.getMostSpecificCause();

        log.error(
                "SSLCommerz {} failed. Exception: {}. Root cause: {}",
                operation,
                exception.getClass().getSimpleName(),
                cause == null
                        ? "Unknown"
                        : cause.getClass().getSimpleName()
        );
    }

    private void validateGatewayPageUrl(String gatewayUrl) {
        try {
            URI uri = URI.create(gatewayUrl);

            String expectedHost = properties.isSandbox()
                    ? "sandbox.sslcommerz.com"
                    : "securepay.sslcommerz.com";

            if (!"https".equalsIgnoreCase(uri.getScheme())
                    || uri.getHost() == null
                    || !expectedHost.equals(
                            uri.getHost().toLowerCase(Locale.ROOT))
                    || uri.getUserInfo() != null
                    || uri.getPort() != -1) {

                throw new ApiException(
                        HttpStatus.BAD_GATEWAY,
                        "SSLCommerz returned an untrusted checkout URL."
                );
            }

        } catch (IllegalArgumentException exception) {
            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "SSLCommerz returned an invalid checkout URL."
            );
        }
    }

    private void requireConfiguration() {
        if (!properties.isConfigured()) {
            throw new ApiException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Payment gateway is not configured."
            );
        }
    }
}
