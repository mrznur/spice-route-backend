package com.spiceroute.feedback.payment;

import com.fasterxml.jackson.annotation.JsonProperty;

public record SslCommerzSessionResponse(
        String status,
        String failedreason,
        String sessionkey,
        @JsonProperty("GatewayPageURL") String gatewayPageUrl
) {
}
