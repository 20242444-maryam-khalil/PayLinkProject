package paylink.fees.strategy;

import java.math.BigDecimal;

public interface FeeStrategy {
    String strategyType();

    BigDecimal calculateFee(FeeCalculationRequest request);
}