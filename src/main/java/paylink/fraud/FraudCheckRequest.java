package paylink.fraud;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record FraudCheckRequest(
    UUID accountId,
    UUID walletId,
    AccountVerificationTier verificationTier,
    boolean accountBlocked,
    BigDecimal amount,
    String currency,
    BigDecimal spentTodayAmount,
    List<Instant> recentPaymentTimestamps,
    Instant evaluatedAt
) {
    public FraudCheckRequest {
        Objects.requireNonNull(accountId, "accountId must not be null");
        Objects.requireNonNull(walletId, "walletId must not be null");
        Objects.requireNonNull(verificationTier, "verificationTier must not be null");
        Objects.requireNonNull(amount, "amount must not be null");
        Objects.requireNonNull(currency, "currency must not be null");
        Objects.requireNonNull(spentTodayAmount, "spentTodayAmount must not be null");
        recentPaymentTimestamps = recentPaymentTimestamps == null
            ? List.of()
            : List.copyOf(recentPaymentTimestamps);
        evaluatedAt = evaluatedAt == null ? Instant.now() : evaluatedAt;
    }
}