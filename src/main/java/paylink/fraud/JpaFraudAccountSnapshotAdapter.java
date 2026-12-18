package paylink.fraud;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import paylink.fraud.FraudRequestBuilder.FraudAccountSnapshot;
import paylink.fraud.FraudRequestBuilder.FraudAccountSnapshotPort;

@Component
public class JpaFraudAccountSnapshotAdapter implements FraudAccountSnapshotPort {

  private final Map<UUID, Instant> blockedUntilByAccount = new ConcurrentHashMap<>();

  @Override
  public FraudAccountSnapshot loadAccountSnapshot(UUID accountId) {
    Instant blockedUntil = blockedUntilByAccount.get(accountId);
    return new FraudAccountSnapshot(AccountVerificationTier.BASIC, false, blockedUntil);
  }

  @Override
  public void persistBlockedUntil(UUID accountId, Instant blockedUntil) {
    if (blockedUntil == null) {
      blockedUntilByAccount.remove(accountId);
    } else {
      blockedUntilByAccount.put(accountId, blockedUntil);
    }
  }
}
