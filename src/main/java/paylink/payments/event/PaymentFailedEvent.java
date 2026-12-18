package paylink.payments.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentFailedEvent(
    String paymentRef,
    String idempotencyKey,
    UUID walletId,
    String walletCode,
    String billerCode,
    BigDecimal heldAmount,
    String currency,
    boolean holdReleased,
    String reason,
    Instant occurredAt) {}
