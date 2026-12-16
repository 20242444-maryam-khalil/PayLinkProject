package paylink.fees.strategy;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import paylink.fees.entity.FeePolicyEntity;

public record FeeCalculationRequest(
        BigDecimal amount,
        String currency,
        FeePolicyEntity policy,
        OffsetDateTime evaluatedAt) {
}