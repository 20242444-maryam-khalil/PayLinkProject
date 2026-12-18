package paylink.fraud;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;
import paylink.fraud.FraudRequestBuilder.FraudPaymentHistoryPort;

@Component
public class FraudPaymentHistoryAdapter implements FraudPaymentHistoryPort {

  @Override
  public BigDecimal sumCompletedOrHeldAmountSince(UUID accountId, UUID walletId, Instant since) {
    return BigDecimal.ZERO;
  }

  @Override
  public List<Instant> findPaymentTimestampsSince(UUID accountId, UUID walletId, Instant since) {
    return List.of();
  }
}
