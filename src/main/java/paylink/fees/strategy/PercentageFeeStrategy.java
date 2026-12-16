package paylink.fees.strategy;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.stereotype.Component;
import paylink.fees.entity.FeePolicyEntity;

@Component
public class PercentageFeeStrategy implements FeeStrategy {

    @Override
    public String strategyType() {
        return "PERCENTAGE";
    }

    @Override
    public BigDecimal calculateFee(FeeCalculationRequest request) {
        FixedFeeStrategy.validateRequest(request);
        FeePolicyEntity policy = request.policy();

        BigDecimal rawFee = request.amount()
                .multiply(policy.getPercentageRate())
                .setScale(4, RoundingMode.HALF_UP);

        if (policy.getMinFee() != null && rawFee.compareTo(policy.getMinFee()) < 0) {
            rawFee = policy.getMinFee();
        }
        if (policy.getMaxFee() != null && rawFee.compareTo(policy.getMaxFee()) > 0) {
            rawFee = policy.getMaxFee();
        }
        return rawFee.setScale(4, RoundingMode.HALF_UP);
    }
}