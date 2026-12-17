package paylink.refunds.dto;

import paylink.refunds.RefundRequestEntity;
import paylink.refunds.RefundStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record RefundResponse(
    UUID id,
    String paymentRef,
    UUID walletId,
    BigDecimal refundAmount,
    String currency,
    RefundStatus status,
    String requestedBy,
    String reason,
    String reviewedBy,
    String reviewNote,
    Instant createdAt,
    Instant reviewedAt
) {
    public static RefundResponse fromEntity(RefundRequestEntity entity) {
        return new RefundResponse(
            entity.getId(),
            entity.getPaymentRef(),
            entity.getWalletId(),
            entity.getRefundAmount(),
            entity.getCurrency(),
            entity.getStatus(),
            entity.getRequestedBy(),
            entity.getReason(),
            entity.getReviewedBy(),
            entity.getReviewNote(),
            entity.getCreatedAt(),
            entity.getReviewedAt()
        );
    }
}