package paylink.fraud.chain;

import paylink.fraud.FraudCheckRequest;
import paylink.fraud.FraudCheckResult;

public class BlockedAccountCheckHandler implements FraudCheckHandler {

    @Override
    public FraudCheckResult handle(FraudCheckRequest request, FraudChainNext next) {
        if (request.accountBlocked()) {
            return FraudCheckResult.rejected(
                "ACCOUNT_BLOCKED",
                "Account " + request.accountId() + " is currently blocked from making payments."
            );
        }
        return next.proceed(request);
    }
}