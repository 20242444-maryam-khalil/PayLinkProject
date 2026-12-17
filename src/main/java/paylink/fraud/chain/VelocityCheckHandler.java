package paylink.fraud.chain;

import paylink.fraud.FraudCheckRequest;
import paylink.fraud.FraudCheckResult;
import paylink.fraud.FraudThresholds;

import java.time.Instant;
import java.util.Objects;

public class VelocityCheckHandler implements FraudCheckHandler {

    private final FraudThresholds thresholds;

    public VelocityCheckHandler(FraudThresholds thresholds) {
        this.thresholds = Objects.requireNonNull(thresholds, "thresholds must not be null");
    }

    @Override
    public FraudCheckResult handle(FraudCheckRequest request, FraudChainNext next) {
        Instant windowStart = request.evaluatedAt().minus(thresholds.velocityWindow());
        long paymentsInWindow = request.recentPaymentTimestamps().stream()
            .filter(ts -> ts != null && !ts.isBefore(windowStart) && !ts.isAfter(request.evaluatedAt()))
            .count();

        if (paymentsInWindow >= thresholds.maxPaymentsInWindow()) {
            return FraudCheckResult.rejectedWithTemporaryBlock(
                "VELOCITY_LIMIT_EXCEEDED",
                String.format(
                    "Account %s exceeded %d payments within %d seconds; blocking account for %d minutes.",
                    request.accountId(),
                    thresholds.maxPaymentsInWindow(),
                    thresholds.velocityWindow().toSeconds(),
                    thresholds.temporaryBlockDuration().toMinutes()
                )
            );
        }

        return next.proceed(request);
    }
}