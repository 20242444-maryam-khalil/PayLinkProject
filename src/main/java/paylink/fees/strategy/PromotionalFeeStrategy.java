package paylink.fees.strategy;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import org.springframework.stereotype.Component;
import paylink.fees.entity.FeePolicyEntity;

@Component
public class PromotionalFeeStrategy implements FeeStrategy {

    @Override
    public String strategyType() {
        return "PROMOTIONAL";
    }

    @Override
    public BigDecimal calculateFee(FeeCalculationRequest request) {
        FixedFeeStrategy.validateRequest(request);
        FeePolicyEntity policy = request.policy();
        OffsetDateTime now = request.evaluatedAt() != null ? request.evaluatedAt() : OffsetDateTime.now();

        boolean withinWindow = policy.isActive()
                && (policy.getEffectiveFrom() == null || !now.isBefore(policy.getEffectiveFrom()))
                && (policy.getEffectiveTo() == null || !now.isAfter(policy.getEffectiveTo()));

        if (withinWindow) {
            return BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
        }
        return policy.getFlatFee().setScale(4, RoundingMode.HALF_UP);
    }
}