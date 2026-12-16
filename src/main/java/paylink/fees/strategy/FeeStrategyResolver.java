package paylink.fees.strategy;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import paylink.fees.entity.FeePolicyEntity;
import paylink.fees.repository.FeePolicyRepository;

@Service
public class FeeStrategyResolver {

    private final FeePolicyRepository feePolicyRepository;
    private final Map<String, FeeStrategy> strategiesByType;

    public FeeStrategyResolver(FeePolicyRepository feePolicyRepository, List<FeeStrategy> strategies) {
        this.feePolicyRepository = feePolicyRepository;
        this.strategiesByType = strategies.stream()
                .collect(Collectors.toUnmodifiableMap(FeeStrategy::strategyType, Function.identity()));
    }

    public BigDecimal calculateForPolicy(String policyCode, BigDecimal amount) {
        FeePolicyEntity policy = feePolicyRepository
                .findByPolicyCodeAndActiveTrue(policyCode)
                .orElseThrow(() -> new IllegalArgumentException("Active fee policy not found: " + policyCode));

        FeeStrategy strategy = strategiesByType.get(policy.getStrategyType());
        if (strategy == null) {
            throw new IllegalStateException("Unsupported fee strategy type: " + policy.getStrategyType());
        }

        return strategy.calculateFee(
                new FeeCalculationRequest(amount, policy.getCurrency(), policy, OffsetDateTime.now()));
    }
}