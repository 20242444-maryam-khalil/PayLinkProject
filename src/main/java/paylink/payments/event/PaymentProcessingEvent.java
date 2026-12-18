package paylink.payments.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PaymentProcessingEvent(
    String paymentRef,
    String idempotencyKey,
    UUID walletId,
    String walletCode,
    String billerCode,
    BigDecimal heldAmount,
    String currency,
    Instant nextRetryAt,
    List<Instant> scheduledRetries,
    String message,
    Instant occurredAt) {}
