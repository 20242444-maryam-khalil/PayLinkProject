package paylink.fraud.chain;

import paylink.fraud.FraudCheckRequest;
import paylink.fraud.FraudCheckResult;

@FunctionalInterface
public interface FraudChainNext {
    FraudCheckResult proceed(FraudCheckRequest request);
}