package paylink.fraud;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import paylink.fraud.chain.BlockedAccountCheckHandler;
import paylink.fraud.chain.DailyTierLimitCheckHandler;
import paylink.fraud.chain.FraudCheckChain;
import paylink.fraud.chain.FraudCheckHandler;
import paylink.fraud.chain.SinglePaymentLimitCheckHandler;
import paylink.fraud.chain.VelocityCheckHandler;

class FraudCheckChainTest {

  private static final UUID ACCOUNT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
  private static final UUID WALLET_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
  private static final Instant NOW = Instant.parse("2026-12-17T20:00:00Z");

  private FraudCheckChain defaultChain() {
    FraudThresholds thresholds = FraudThresholds.payLinkDefaults();
    return new FraudCheckChain(
        List.of(
            new BlockedAccountCheckHandler(),
            new SinglePaymentLimitCheckHandler(thresholds),
            new DailyTierLimitCheckHandler(thresholds),
            new VelocityCheckHandler(thresholds)));
  }

  private FraudCheckRequest validRequest() {
    return new FraudCheckRequest(
        ACCOUNT_ID,
        WALLET_ID,
        AccountVerificationTier.BASIC,
        false,
        new BigDecimal("100.00"),
        "EGP",
        new BigDecimal("200.00"),
        List.of(),
        NOW);
  }

  @Test
  void payLinkDefaultsAndDailyLimitsMatchExpectedValues() {
    FraudThresholds defaults = FraudThresholds.payLinkDefaults();

    assertEquals(0, new BigDecimal("5.00").compareTo(defaults.minSinglePayment()));
    assertEquals(0, new BigDecimal("10000.00").compareTo(defaults.maxSinglePayment()));
    assertEquals(0, new BigDecimal("5000.00").compareTo(defaults.basicDailyLimit()));
    assertEquals(0, new BigDecimal("30000.00").compareTo(defaults.verifiedDailyLimit()));
    assertEquals(5, defaults.maxPaymentsInWindow());
    assertEquals(Duration.ofSeconds(60), defaults.velocityWindow());
    assertEquals(Duration.ofMinutes(10), defaults.temporaryBlockDuration());

    assertEquals(
        0,
        defaults
            .basicDailyLimit()
            .compareTo(defaults.dailyLimitFor(AccountVerificationTier.BASIC)));
    assertEquals(
        0,
        defaults
            .verifiedDailyLimit()
            .compareTo(defaults.dailyLimitFor(AccountVerificationTier.VERIFIED)));
  }

  @Test
  void requestAndResultFactoriesHandleNullsAndDefaults() {
    List<Instant> mutableTimestamps = new ArrayList<>();
    mutableTimestamps.add(NOW.minusSeconds(10));

    FraudCheckRequest withNullOptionalFields =
        new FraudCheckRequest(
            ACCOUNT_ID,
            WALLET_ID,
            AccountVerificationTier.BASIC,
            false,
            new BigDecimal("50.00"),
            "EGP",
            BigDecimal.ZERO,
            null,
            null);

    assertNotNull(withNullOptionalFields.recentPaymentTimestamps());
    assertTrue(withNullOptionalFields.recentPaymentTimestamps().isEmpty());
    assertNotNull(withNullOptionalFields.evaluatedAt());

    FraudCheckRequest defensiveCopyRequest =
        new FraudCheckRequest(
            ACCOUNT_ID,
            WALLET_ID,
            AccountVerificationTier.BASIC,
            false,
            new BigDecimal("50.00"),
            "EGP",
            BigDecimal.ZERO,
            mutableTimestamps,
            NOW);
    mutableTimestamps.clear();
    assertEquals(1, defensiveCopyRequest.recentPaymentTimestamps().size());

    FraudCheckResult allowed = FraudCheckResult.allow();
    assertTrue(allowed.approved());
    assertFalse(allowed.triggerTemporaryBlock());

    FraudCheckResult rejected = FraudCheckResult.rejected("CODE", "msg");
    assertFalse(rejected.approved());
    assertFalse(rejected.triggerTemporaryBlock());

    FraudCheckResult tempBlocked = FraudCheckResult.rejectedWithTemporaryBlock("VEL", "blocked");
    assertFalse(tempBlocked.approved());
    assertTrue(tempBlocked.triggerTemporaryBlock());

    assertThrows(NullPointerException.class, () -> FraudCheckResult.rejected(null, "msg"));
    assertThrows(NullPointerException.class, () -> FraudCheckResult.rejected("CODE", null));
  }

  @Test
  void chainApprovesValidPaymentWhenAllChecksPass() {
    FraudCheckResult result = defaultChain().evaluate(validRequest());

    assertTrue(result.approved());
    assertEquals("APPROVED", result.reasonCode());
    assertFalse(result.triggerTemporaryBlock());
  }

  @Test
  void blockedAccountRejectsImmediatelyWithoutCallingDownstreamHandlers() {
    AtomicBoolean downstreamCalled = new AtomicBoolean(false);
    FraudCheckHandler spyHandler =
        (req, next) -> {
          downstreamCalled.set(true);
          return next.proceed(req);
        };

    FraudCheckChain chain =
        new FraudCheckChain(List.of(new BlockedAccountCheckHandler(), spyHandler));

    FraudCheckRequest blockedReq =
        new FraudCheckRequest(
            ACCOUNT_ID,
            WALLET_ID,
            AccountVerificationTier.VERIFIED,
            true,
            new BigDecimal("50.00"),
            "EGP",
            BigDecimal.ZERO,
            List.of(),
            NOW);

    FraudCheckResult result = chain.evaluate(blockedReq);

    assertFalse(result.approved());
    assertEquals("ACCOUNT_BLOCKED", result.reasonCode());
    assertFalse(result.triggerTemporaryBlock());
    assertFalse(downstreamCalled.get());
  }

  @Test
  void singlePaymentLimitEnforcesMinMaxAndExactBoundaries() {
    FraudCheckChain chain = defaultChain();

    FraudCheckRequest belowMin =
        new FraudCheckRequest(
            ACCOUNT_ID,
            WALLET_ID,
            AccountVerificationTier.BASIC,
            false,
            new BigDecimal("4.99"),
            "EGP",
            BigDecimal.ZERO,
            List.of(),
            NOW);
    FraudCheckResult belowResult = chain.evaluate(belowMin);
    assertFalse(belowResult.approved());
    assertEquals("SINGLE_PAYMENT_BELOW_MIN", belowResult.reasonCode());

    FraudCheckRequest atMin =
        new FraudCheckRequest(
            ACCOUNT_ID,
            WALLET_ID,
            AccountVerificationTier.BASIC,
            false,
            new BigDecimal("5.00"),
            "EGP",
            BigDecimal.ZERO,
            List.of(),
            NOW);
    assertTrue(chain.evaluate(atMin).approved());

    FraudCheckRequest atMax =
        new FraudCheckRequest(
            ACCOUNT_ID,
            WALLET_ID,
            AccountVerificationTier.VERIFIED,
            false,
            new BigDecimal("10000.00"),
            "EGP",
            BigDecimal.ZERO,
            List.of(),
            NOW);
    assertTrue(chain.evaluate(atMax).approved());

    FraudCheckRequest aboveMax =
        new FraudCheckRequest(
            ACCOUNT_ID,
            WALLET_ID,
            AccountVerificationTier.VERIFIED,
            false,
            new BigDecimal("10000.01"),
            "EGP",
            BigDecimal.ZERO,
            List.of(),
            NOW);
    FraudCheckResult aboveResult = chain.evaluate(aboveMax);
    assertFalse(aboveResult.approved());
    assertEquals("SINGLE_PAYMENT_ABOVE_MAX", aboveResult.reasonCode());
  }

  @Test
  void dailyTierLimitEnforcesBasicAndVerifiedCaps() {
    FraudCheckChain chain = defaultChain();

    FraudCheckRequest basicExactLimit =
        new FraudCheckRequest(
            ACCOUNT_ID,
            WALLET_ID,
            AccountVerificationTier.BASIC,
            false,
            new BigDecimal("500.00"),
            "EGP",
            new BigDecimal("4500.00"),
            List.of(),
            NOW);
    assertTrue(chain.evaluate(basicExactLimit).approved());

    FraudCheckRequest basicOverLimit =
        new FraudCheckRequest(
            ACCOUNT_ID,
            WALLET_ID,
            AccountVerificationTier.BASIC,
            false,
            new BigDecimal("500.01"),
            "EGP",
            new BigDecimal("4500.00"),
            List.of(),
            NOW);
    FraudCheckResult basicOverResult = chain.evaluate(basicOverLimit);
    assertFalse(basicOverResult.approved());
    assertEquals("DAILY_TIER_LIMIT_EXCEEDED", basicOverResult.reasonCode());

    FraudCheckRequest verifiedWithinLimit =
        new FraudCheckRequest(
            ACCOUNT_ID,
            WALLET_ID,
            AccountVerificationTier.VERIFIED,
            false,
            new BigDecimal("5000.00"),
            "EGP",
            new BigDecimal("25000.00"),
            List.of(),
            NOW);
    assertTrue(chain.evaluate(verifiedWithinLimit).approved());

    FraudCheckRequest verifiedOverLimit =
        new FraudCheckRequest(
            ACCOUNT_ID,
            WALLET_ID,
            AccountVerificationTier.VERIFIED,
            false,
            new BigDecimal("5000.01"),
            "EGP",
            new BigDecimal("25000.00"),
            List.of(),
            NOW);
    FraudCheckResult verifiedOverResult = chain.evaluate(verifiedOverLimit);
    assertFalse(verifiedOverResult.approved());
    assertEquals("DAILY_TIER_LIMIT_EXCEEDED", verifiedOverResult.reasonCode());
  }

  @Test
  void velocityCheckIgnoresOutsideWindowAndRejectsWithTemporaryBlockAtThreshold() {
    FraudCheckChain chain = defaultChain();

    List<Instant> timestampsWithOldAndFuture =
        List.of(
            NOW.minusSeconds(61), // outside 60s window
            NOW.minusSeconds(50),
            NOW.minusSeconds(40),
            NOW.minusSeconds(30),
            NOW.minusSeconds(20),
            NOW.plusSeconds(5) // after evaluatedAt
            );

    // Only 4 timestamps fall inside [NOW - 60s, NOW], below threshold of 5
    FraudCheckRequest fourInWindow =
        new FraudCheckRequest(
            ACCOUNT_ID,
            WALLET_ID,
            AccountVerificationTier.BASIC,
            false,
            new BigDecimal("50.00"),
            "EGP",
            BigDecimal.ZERO,
            timestampsWithOldAndFuture,
            NOW);
    assertTrue(chain.evaluate(fourInWindow).approved());

    // 5 timestamps inside [NOW - 60s, NOW] triggers temporary block
    List<Instant> fiveInWindow =
        List.of(
            NOW.minusSeconds(59),
            NOW.minusSeconds(45),
            NOW.minusSeconds(30),
            NOW.minusSeconds(15),
            NOW);

    FraudCheckRequest fiveRequest =
        new FraudCheckRequest(
            ACCOUNT_ID,
            WALLET_ID,
            AccountVerificationTier.BASIC,
            false,
            new BigDecimal("50.00"),
            "EGP",
            BigDecimal.ZERO,
            fiveInWindow,
            NOW);
    FraudCheckResult velocityResult = chain.evaluate(fiveRequest);

    assertFalse(velocityResult.approved());
    assertEquals("VELOCITY_LIMIT_EXCEEDED", velocityResult.reasonCode());
    assertTrue(velocityResult.triggerTemporaryBlock());
  }

  @Test
  void chainRejectsNullRequestAndNullHandlers() {
    assertThrows(NullPointerException.class, () -> new FraudCheckChain(null));
    assertThrows(NullPointerException.class, () -> defaultChain().evaluate(null));
  }
}
