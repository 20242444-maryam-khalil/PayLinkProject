package paylink.fraud;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import paylink.fraud.chain.BillerActiveCheckHandler;
import paylink.fraud.chain.FraudCheckChain;
import paylink.fraud.chain.FraudCheckHandler;

class BillerActiveCheckTest {

  private static final UUID ACCOUNT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
  private static final UUID WALLET_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
  private static final Instant NOW = Instant.parse("2026-12-17T20:00:00Z");

  private FraudCheckRequest request() {
    return new FraudCheckRequest(
        ACCOUNT_ID,
        WALLET_ID,
        AccountVerificationTier.BASIC,
        false,
        new BigDecimal("100.00"),
        "EGP",
        BigDecimal.ZERO,
        List.of(),
        NOW);
  }

  @Test
  void rejectsWhenBillerIsDisabledAndSkipsDownstreamHandlers() {
    AtomicBoolean downstreamCalled = new AtomicBoolean(false);
    FraudCheckHandler spy =
        (req, next) -> {
          downstreamCalled.set(true);
          return next.proceed(req);
        };

    FraudCheckChain chain = new FraudCheckChain(List.of(new BillerActiveCheckHandler(false), spy));
    FraudCheckResult result = chain.evaluate(request());

    assertFalse(result.approved());
    assertEquals("BILLER_DISABLED", result.reasonCode());
    assertFalse(downstreamCalled.get());
  }

  @Test
  void allowsWhenBillerIsActiveAndContinuesChain() {
    FraudCheckChain chain = new FraudCheckChain(List.of(new BillerActiveCheckHandler(true)));
    FraudCheckResult result = chain.evaluate(request());

    assertTrue(result.approved());
    assertEquals("APPROVED", result.reasonCode());
  }
}