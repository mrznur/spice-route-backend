package com.spiceroute.feedback.payment;

import com.fasterxml.jackson.annotation.JsonProperty;

public record SslCommerzValidationResponse(
        String status,
        @JsonProperty("tran_id") String transactionId,
        @JsonProperty("val_id") String validationId,
        String amount,
        String currency,
        @JsonProperty("bank_tran_id") String bankTransactionId,
        @JsonProperty("card_type") String cardType,
        @JsonProperty("card_brand") String cardBrand,
        @JsonProperty("card_issuer") String cardIssuer,
        @JsonProperty("card_issuer_country") String cardIssuerCountry,
        @JsonProperty("card_issuer_country_code") String cardIssuerCountryCode,
        @JsonProperty("risk_level") String riskLevel,
        @JsonProperty("risk_title") String riskTitle
) {
}
