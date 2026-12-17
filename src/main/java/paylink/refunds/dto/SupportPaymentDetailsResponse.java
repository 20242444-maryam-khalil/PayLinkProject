package paylink.refunds.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import paylink.payments.entity.PaymentEntity;
import paylink.payments.state.PaymentStatus;

public record SupportPaymentDetailsResponse(
    UUID id,
    String paymentRef,
    UUID walletId,
    String billerCode,
    String customerRef,
    BigDecimal billAmount,
    BigDecimal feeAmount,
    BigDecimal totalAmount,
    String currency,
    PaymentStatus status,
    int retryCount,
    String failureReason,
    Instant createdAt,
    Instant updatedAt,
    List<PaymentHistoryEntryDto> history
) {
    public static SupportPaymentDetailsResponse from(PaymentEntity payment,
                                                     List<PaymentHistoryEntryDto> history) {
        return new SupportPaymentDetailsResponse(
            payment.getId(),
            payment.getPaymentRef(),
            payment.getWalletId(),
            payment.getBillerCode(),
            payment.getCustomerRef(),
            payment.getBillAmount(),
            payment.getFeeAmount(),
            payment.getTotalAmount(),
            payment.getCurrency(),
            payment.getStatus(),
            payment.getRetryCount(),
            payment.getFailureReason(),
            payment.getCreatedAt(),
            payment.getUpdatedAt(),
            List.copyOf(history)
        );
    }
}