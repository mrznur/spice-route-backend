package com.spiceroute.feedback.repository;

import com.spiceroute.feedback.domain.Payment;
import com.spiceroute.feedback.domain.PaymentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payment p WHERE p.id = :paymentId")
    Optional<Payment> findByIdForUpdate(
            @Param("paymentId") UUID paymentId
    );


    Optional<Payment> findByRestaurantIdAndIdempotencyKey(
            UUID restaurantId,
            String idempotencyKey
    );

    Optional<Payment> findByMerchantTransactionId(String merchantTransactionId);

    Optional<Payment> findFirstByRestaurantIdAndStatusOrderByCreatedAtDesc(
            UUID restaurantId,
            com.spiceroute.feedback.domain.PaymentStatus status
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT p FROM Payment p
            WHERE p.merchantTransactionId = :transactionId
            """)
    Optional<Payment> findByMerchantTransactionIdForUpdate(
            @Param("transactionId") String transactionId
    );

    Page<Payment> findByRestaurantIdOrderByCreatedAtDesc(
            UUID restaurantId,
            Pageable pageable
    );

    Page<Payment> findByRestaurantId(
            UUID restaurantId,
            Pageable pageable
    );

    Page<Payment> findByStatusOrderByCreatedAtDesc(
            PaymentStatus status,
            Pageable pageable
    );

    @Query(
            value = """
                    SELECT p FROM Payment p
                    WHERE (:status IS NULL OR p.status = :status)
                      AND (:restaurantId IS NULL OR p.restaurantId = :restaurantId)
                      AND (
                          :transactionId IS NULL
                          OR LOWER(p.merchantTransactionId) LIKE LOWER(CONCAT('%', :transactionId, '%'))
                          OR LOWER(COALESCE(p.sslcommerzTransactionId, '')) LIKE LOWER(CONCAT('%', :transactionId, '%'))
                          OR LOWER(COALESCE(p.sslcommerzBankTransactionId, '')) LIKE LOWER(CONCAT('%', :transactionId, '%'))
                      )
                    """,
            countQuery = """
                    SELECT COUNT(p) FROM Payment p
                    WHERE (:status IS NULL OR p.status = :status)
                      AND (:restaurantId IS NULL OR p.restaurantId = :restaurantId)
                      AND (
                          :transactionId IS NULL
                          OR LOWER(p.merchantTransactionId) LIKE LOWER(CONCAT('%', :transactionId, '%'))
                          OR LOWER(COALESCE(p.sslcommerzTransactionId, '')) LIKE LOWER(CONCAT('%', :transactionId, '%'))
                          OR LOWER(COALESCE(p.sslcommerzBankTransactionId, '')) LIKE LOWER(CONCAT('%', :transactionId, '%'))
                      )
                    """
    )
    Page<Payment> searchAdminPayments(
            @Param("status") PaymentStatus status,
            @Param("restaurantId") UUID restaurantId,
            @Param("transactionId") String transactionId,
            Pageable pageable
    );
}
