package com.spiceroute.feedback.payment;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

public record SslCommerzTransactionQueryResponse(
        @JsonProperty("APIConnect") String apiConnect,
        @JsonProperty("no_of_trans_found") Integer transactionsFound,
        List<SslCommerzTransactionRecord> element
) {
}
