package paylink.fees.strategy;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.stereotype.Component;

@Component
public class FixedFeeStrategy implements FeeStrategy {

    @Override
    public String strategyType() {
        return "FLAT";
    }

    @Override
    public BigDecimal calculateFee(FeeCalculationRequest request) {
        validateRequest(request);
        return request.policy().getFlatFee().setScale(4, RoundingMode.HALF_UP);
    }

    static void validateRequest(FeeCalculationRequest request) {
        if (request == null || request.policy() == null || request.amount() == null) {
            throw new IllegalArgumentException("Fee calculation request, policy, and amount are required");
        }
        if (request.amount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Transaction amount must be positive");
        }
    }
}