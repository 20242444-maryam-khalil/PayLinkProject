package paylink.fraud.chain;

import paylink.fraud.FraudCheckRequest;
import paylink.fraud.FraudCheckResult;

@FunctionalInterface
public interface FraudCheckHandler {
    FraudCheckResult handle(FraudCheckRequest request, FraudChainNext next);
}