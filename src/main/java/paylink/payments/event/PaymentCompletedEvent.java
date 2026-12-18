package paylink.payments.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentCompletedEvent(
    String paymentRef,
    String idempotencyKey,
    UUID walletId,
    String walletCode,
    String agentWalletCode,
    String billerCode,
    BigDecimal totalAmount,
    BigDecimal feeAmount,
    String currency,
    String captureTransactionRef,
    Instant occurredAt) {}
