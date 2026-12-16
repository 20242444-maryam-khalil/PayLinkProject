package paylink.fees.strategy;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import org.springframework.stereotype.Component;
import paylink.fees.entity.FeePolicyEntity;
import paylink.fees.entity.FeeTierEntity;

@Component
public class TieredFeeStrategy implements FeeStrategy {

  @Override
  public String strategyType() {
    return "TIERED";
  }

  @Override
  public BigDecimal calculateFee(FeeCalculationRequest request) {
    FixedFeeStrategy.validateRequest(request);
    FeePolicyEntity policy = request.policy();
    BigDecimal amount = request.amount();

    FeeTierEntity matchedTier =
        policy.getTiers().stream()
            .sorted(Comparator.comparingInt(FeeTierEntity::getPriority))
            .filter(
                tier ->
                    amount.compareTo(tier.getMinAmount()) >= 0
                        && (tier.getMaxAmount() == null
                            || amount.compareTo(tier.getMaxAmount()) <= 0))
            .findFirst()
            .orElseThrow(
                () ->
                    new IllegalStateException(
                        "No fee tier configured for amount "
                            + amount
                            + " on policy "
                            + policy.getPolicyCode()));

    BigDecimal percentagePart = amount.multiply(matchedTier.getPercentageRate());
    return matchedTier.getFlatFee().add(percentagePart).setScale(4, RoundingMode.HALF_UP);
  }
}
