package paylink.fraud;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Objects;

public record FraudThresholds(
    BigDecimal minSinglePayment,
    BigDecimal maxSinglePayment,
    BigDecimal basicDailyLimit,
    BigDecimal verifiedDailyLimit,
    int maxPaymentsInWindow,
    Duration velocityWindow,
    Duration temporaryBlockDuration
) {
    public FraudThresholds {
        Objects.requireNonNull(minSinglePayment, "minSinglePayment must not be null");
        Objects.requireNonNull(maxSinglePayment, "maxSinglePayment must not be null");
        Objects.requireNonNull(basicDailyLimit, "basicDailyLimit must not be null");
        Objects.requireNonNull(verifiedDailyLimit, "verifiedDailyLimit must not be null");
        Objects.requireNonNull(velocityWindow, "velocityWindow must not be null");
        Objects.requireNonNull(temporaryBlockDuration, "temporaryBlockDuration must not be null");
    }

    public static FraudThresholds payLinkDefaults() {
        return new FraudThresholds(
            new BigDecimal("5.00"),
            new BigDecimal("10000.00"),
            new BigDecimal("5000.00"),
            new BigDecimal("30000.00"),
            5,
            Duration.ofSeconds(60),
            Duration.ofMinutes(10)
        );
    }

    public BigDecimal dailyLimitFor(AccountVerificationTier tier) {
        return tier == AccountVerificationTier.VERIFIED ? verifiedDailyLimit : basicDailyLimit;
    }
}