package com.spiceroute.feedback.payment;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

public record SslCommerzTransactionQueryResponse(
        @JsonProperty("APIConnect") String apiConnect,
        @JsonProperty("no_of_trans_found") Integer transactionsFound,
        @JsonProperty("status") String status,
        List<SslCommerzTransactionRecord> element
) {
    public SslCommerzTransactionQueryResponse(
            String apiConnect,
            Integer transactionsFound,
            List<SslCommerzTransactionRecord> element
    ) {
        this(apiConnect, transactionsFound, null, element);
    }
}
