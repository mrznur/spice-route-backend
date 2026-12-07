package com.spiceroute.feedback.payment;

import com.fasterxml.jackson.annotation.JsonProperty;

public record SslCommerzTransactionRecord(
        @JsonProperty("tran_id") String transactionId,
        @JsonProperty("val_id") String validationId,
        String status,
        String amount,
        @JsonProperty("currency_type") String currency,
        @JsonProperty("bank_tran_id") String bankTransactionId,
        @JsonProperty("risk_level") String riskLevel,
        @JsonProperty("risk_title") String riskTitle
) {
}
