package paylink.fraud.chain;

import paylink.fraud.FraudCheckRequest;
import paylink.fraud.FraudCheckResult;
import paylink.fraud.FraudThresholds;

import java.math.BigDecimal;
import java.util.Objects;

public class SinglePaymentLimitCheckHandler implements FraudCheckHandler {

    private final FraudThresholds thresholds;

    public SinglePaymentLimitCheckHandler(FraudThresholds thresholds) {
        this.thresholds = Objects.requireNonNull(thresholds, "thresholds must not be null");
    }

    @Override
    public FraudCheckResult handle(FraudCheckRequest request, FraudChainNext next) {
        BigDecimal amount = request.amount();
        BigDecimal min = thresholds.minSinglePayment();
        BigDecimal max = thresholds.maxSinglePayment();

        if (amount.compareTo(min) < 0) {
            return FraudCheckResult.rejected(
                "SINGLE_PAYMENT_BELOW_MIN",
                String.format(
                    "Payment amount %s %s is below the minimum single-payment limit of %s %s.",
                    amount.toPlainString(), request.currency(), min.toPlainString(), request.currency()
                )
            );
        }

        if (amount.compareTo(max) > 0) {
            return FraudCheckResult.rejected(
                "SINGLE_PAYMENT_ABOVE_MAX",
                String.format(
                    "Payment amount %s %s exceeds the maximum single-payment limit of %s %s.",
                    amount.toPlainString(), request.currency(), max.toPlainString(), request.currency()
                )
            );
        }

        return next.proceed(request);
    }
}