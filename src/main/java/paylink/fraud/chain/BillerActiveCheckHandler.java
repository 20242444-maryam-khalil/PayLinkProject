package paylink.fraud.chain;

import paylink.fraud.FraudCheckRequest;
import paylink.fraud.FraudCheckResult;

public class BillerActiveCheckHandler implements FraudCheckHandler {

  private final boolean billerActive;

  public BillerActiveCheckHandler(boolean billerActive) {
    this.billerActive = billerActive;
  }

  @Override
  public FraudCheckResult handle(FraudCheckRequest request, FraudChainNext next) {
    if (!billerActive) {
      return FraudCheckResult.rejected(
          "BILLER_DISABLED",
          "Biller is currently disabled for account " + request.accountId() + ".");
    }
    return next.proceed(request);
  }
}
