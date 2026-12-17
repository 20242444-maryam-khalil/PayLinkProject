package paylink.fraud.chain;

import paylink.fraud.FraudCheckRequest;
import paylink.fraud.FraudCheckResult;
import paylink.fraud.FraudThresholds;

import java.math.BigDecimal;
import java.util.Objects;

public class DailyTierLimitCheckHandler implements FraudCheckHandler {

    private final FraudThresholds thresholds;

    public DailyTierLimitCheckHandler(FraudThresholds thresholds) {
        this.thresholds = Objects.requireNonNull(thresholds, "thresholds must not be null");
    }

    @Override
    public FraudCheckResult handle(FraudCheckRequest request, FraudChainNext next) {
        BigDecimal projectedDailyTotal = request.spentTodayAmount().add(request.amount());
        BigDecimal dailyLimit = thresholds.dailyLimitFor(request.verificationTier());

        if (projectedDailyTotal.compareTo(dailyLimit) > 0) {
            return FraudCheckResult.rejected(
                "DAILY_TIER_LIMIT_EXCEEDED",
                String.format(
                    "Projected daily total %s %s (spent today: %s %s + requested: %s %s) exceeds the %s daily limit of %s %s.",
                    projectedDailyTotal.toPlainString(), request.currency(),
                    request.spentTodayAmount().toPlainString(), request.currency(),
                    request.amount().toPlainString(), request.currency(),
                    request.verificationTier().name(),
                    dailyLimit.toPlainString(), request.currency()
                )
            );
        }

        return next.proceed(request);
    }
}