package paylink.fraud;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import paylink.fraud.chain.FraudCheckChain;

@Component
public class FraudRequestBuilder {

  private final FraudAccountSnapshotPort accountSnapshotPort;
  private final FraudPaymentHistoryPort paymentHistoryPort;
  private final FraudCheckChain fraudCheckChain;
  private final FraudThresholds fraudThresholds;

  public FraudRequestBuilder(
      FraudAccountSnapshotPort accountSnapshotPort,
      FraudPaymentHistoryPort paymentHistoryPort,
      FraudCheckChain fraudCheckChain,
      FraudThresholds fraudThresholds) {
    this.accountSnapshotPort = Objects.requireNonNull(accountSnapshotPort);
    this.paymentHistoryPort = Objects.requireNonNull(paymentHistoryPort);
    this.fraudCheckChain = Objects.requireNonNull(fraudCheckChain);
    this.fraudThresholds = Objects.requireNonNull(fraudThresholds);
  }

  @Transactional(readOnly = true)
  public FraudCheckRequest buildRequest(
      UUID accountId, UUID walletId, BigDecimal totalAmount, String currency, Instant evaluatedAt) {
    Instant now = evaluatedAt != null ? evaluatedAt : Instant.now();
    FraudAccountSnapshot account = accountSnapshotPort.loadAccountSnapshot(accountId);

    boolean isCurrentlyBlocked =
        account.permanentlyBlocked()
            || (account.blockedUntil() != null && now.isBefore(account.blockedUntil()));

    Instant startOfDayUtc =
        now.atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant();
    BigDecimal spentToday =
        paymentHistoryPort.sumCompletedOrHeldAmountSince(accountId, walletId, startOfDayUtc);

    Instant windowStart = now.minus(fraudThresholds.velocityWindow());
    List<Instant> recentTimestamps =
        paymentHistoryPort.findPaymentTimestampsSince(accountId, walletId, windowStart);

    return new FraudCheckRequest(
        accountId,
        walletId,
        account.verificationTier(),
        isCurrentlyBlocked,
        totalAmount,
        currency,
        spentToday != null ? spentToday : BigDecimal.ZERO,
        recentTimestamps,
        now);
  }

  @Transactional
  public FraudCheckResult evaluateAndEnforceVelocityBlock(
      UUID accountId, UUID walletId, BigDecimal totalAmount, String currency, Instant evaluatedAt) {
    Instant now = evaluatedAt != null ? evaluatedAt : Instant.now();
    FraudCheckRequest request = buildRequest(accountId, walletId, totalAmount, currency, now);
    FraudCheckResult result = fraudCheckChain.evaluate(request);

    if (!result.approved() && isVelocityHit(result)) {
      Duration blockFor =
          fraudThresholds.temporaryBlockDuration() != null
              ? fraudThresholds.temporaryBlockDuration()
              : Duration.ofMinutes(10);
      Instant blockedUntil = now.plus(blockFor);
      accountSnapshotPort.persistBlockedUntil(accountId, blockedUntil);
    }

    return result;
  }

  private boolean isVelocityHit(FraudCheckResult result) {
    return result.triggerTemporaryBlock()
        || "VELOCITY LIMIT EXCEEDED".equalsIgnoreCase(result.reasonCode());
  }

  public record FraudAccountSnapshot(
      AccountVerificationTier verificationTier, boolean permanentlyBlocked, Instant blockedUntil) {}

  public interface FraudAccountSnapshotPort {
    FraudAccountSnapshot loadAccountSnapshot(UUID accountId);

    void persistBlockedUntil(UUID accountId, Instant blockedUntil);
  }

  public interface FraudPaymentHistoryPort {
    BigDecimal sumCompletedOrHeldAmountSince(UUID accountId, UUID walletId, Instant since);

    List<Instant> findPaymentTimestampsSince(UUID accountId, UUID walletId, Instant since);
  }
}
