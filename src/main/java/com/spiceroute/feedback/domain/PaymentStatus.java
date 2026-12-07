package com.spiceroute.feedback.domain;
import com.spiceroute.feedback.domain.PaymentStatus;

public enum PaymentStatus {
    PENDING,
    VALID,
    FAILED,
    CANCELLED,
    REVIEW_REQUIRED,
    REVIEW_REJECTED
}
