package paylink.payments;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import paylink.payments.entity.PaymentEntity;
import paylink.payments.entity.PaymentStateHistoryEntity;
import paylink.payments.state.InvalidPaymentStateTransitionException;
import paylink.payments.state.PaymentContext;
import paylink.payments.state.PaymentStateRegistry;
import paylink.payments.state.PaymentStatus;

/**
 * TDD guard for the payment state machine (FR-11): only the legal lifecycle transitions from the
 * student brief (section 2.5) are allowed, every other combination is rejected, and every allowed
 * transition appends a payment_state_history row.
 *
 * <p>Legal transitions: INITIATED -> FUNDS_HELD / REJECTED; FUNDS_HELD -> SENT_TO_BILLER;
 * SENT_TO_BILLER -> COMPLETED / FAILED / UNKNOWN; UNKNOWN -> COMPLETED / FAILED; FAILED ->
 * REFUNDED; COMPLETED -> REFUNDED (FR-27 refund of a completed payment, via the support approval
 * workflow). REJECTED and REFUNDED are terminal.
 */
class PaymentStateTransitionGuardTest {

  private final PaymentStateRegistry registry = new PaymentStateRegistry();
  private final List<PaymentStateHistoryEntity> history = new ArrayList<>();

  private PaymentEntity paymentIn(PaymentStatus status) {
    PaymentEntity payment =
        new PaymentEntity(
            "PAY-GUARD",
            "idem-guard",
            UUID.randomUUID(),
            "ELECTRO_CO",
            "METER-1",
            new BigDecimal("350.00"),
            new BigDecimal("2.50"),
            new BigDecimal("352.50"),
            "EGP");
    payment.setStatus(status);
    return payment;
  }

  private PaymentContext contextFor(PaymentStatus status) {
    return new PaymentContext(
        paymentIn(status),
        registry,
        (payment, from, to, reason, at) -> {
          PaymentStateHistoryEntity entry =
              new PaymentStateHistoryEntity(
                  payment.getId(), payment.getPaymentRef(), from, to, reason, at);
          history.add(entry);
          return entry;
        });
  }

  private static void assertLegal(Runnable transition) {
    assertDoesNotThrow(transition::run);
  }

  private static void assertIllegal(Runnable transition) {
    assertThrows(InvalidPaymentStateTransitionException.class, transition::run);
  }

  @Test
  @DisplayName("Every legal transition succeeds and appends a history row")
  void legalTransitionsSucceedAndAppendHistory() {
    PaymentContext initiated = contextFor(PaymentStatus.INITIATED);
    initiated.holdFunds("fraud passed");
    assertEquals(PaymentStatus.FUNDS_HELD, currentStatus(initiated));

    PaymentContext fundsHeld = contextFor(PaymentStatus.FUNDS_HELD);
    fundsHeld.markSentToBiller("dispatched");

    PaymentContext sentToBiller = contextFor(PaymentStatus.SENT_TO_BILLER);
    sentToBiller.markCompleted("biller confirmed");
    sentToBiller = contextFor(PaymentStatus.SENT_TO_BILLER);
    sentToBiller.markFailed("biller refused");
    sentToBiller = contextFor(PaymentStatus.SENT_TO_BILLER);
    sentToBiller.markUnknown("10s timeout");

    PaymentContext unknown = contextFor(PaymentStatus.UNKNOWN);
    unknown.markCompleted("confirmed on re-query");
    unknown = contextFor(PaymentStatus.UNKNOWN);
    unknown.markFailed("refused on re-query");

    PaymentContext failed = contextFor(PaymentStatus.FAILED);
    failed.markRefunded("hold released");

    PaymentContext completed = contextFor(PaymentStatus.COMPLETED);
    completed.markRefunded("refund approved by support (FR-27)");

    PaymentContext rejected = contextFor(PaymentStatus.INITIATED);
    rejected.reject("blocked account");

    assertEquals(10, history.size());
    history.forEach(entry -> assertEquals("PAY-GUARD", entry.getPaymentRef()));
  }

  @Test
  @DisplayName("INITIATED rejects biller-facing transitions (must hold funds or reject first)")
  void initiatedCannotSkipAhead() {
    assertIllegal(() -> contextFor(PaymentStatus.INITIATED).markSentToBiller("skip"));
    assertIllegal(() -> contextFor(PaymentStatus.INITIATED).markCompleted("skip"));
    assertIllegal(() -> contextFor(PaymentStatus.INITIATED).markFailed("skip"));
    assertIllegal(() -> contextFor(PaymentStatus.INITIATED).markUnknown("skip"));
    assertIllegal(() -> contextFor(PaymentStatus.INITIATED).markRefunded("skip"));
  }

  @Test
  @DisplayName("FUNDS_HELD cannot complete, fail, go UNKNOWN or refund before the biller is called")
  void fundsHeldCannotSkipBiller() {
    assertIllegal(() -> contextFor(PaymentStatus.FUNDS_HELD).markCompleted("skip"));
    assertIllegal(() -> contextFor(PaymentStatus.FUNDS_HELD).markFailed("skip"));
    assertIllegal(() -> contextFor(PaymentStatus.FUNDS_HELD).markUnknown("skip"));
    assertIllegal(() -> contextFor(PaymentStatus.FUNDS_HELD).markRefunded("skip"));
    assertIllegal(() -> contextFor(PaymentStatus.FUNDS_HELD).holdFunds("already held"));
    assertIllegal(() -> contextFor(PaymentStatus.FUNDS_HELD).reject("too late"));
  }

  @Test
  @DisplayName("Terminal states REJECTED and REFUNDED accept no further transition")
  void terminalStatesAreTerminal() {
    for (Runnable transition :
        transitionsFromTerminal(PaymentStatus.REJECTED, PaymentStatus.REFUNDED)) {
      assertIllegal(transition);
    }
  }

  @Test
  @DisplayName("COMPLETED is final except for the FR-27 support-approved refund")
  void completedOnlyAllowsRefund() {
    PaymentContext completed = contextFor(PaymentStatus.COMPLETED);
    assertLegal(() -> completed.markRefunded("FR-27"));
    assertIllegal(() -> contextFor(PaymentStatus.COMPLETED).markFailed("cannot fail"));
    assertIllegal(() -> contextFor(PaymentStatus.COMPLETED).markUnknown("cannot go unknown"));
    assertIllegal(() -> contextFor(PaymentStatus.COMPLETED).markSentToBiller("already sent"));
    assertIllegal(() -> contextFor(PaymentStatus.COMPLETED).holdFunds("already captured"));
  }

  @Test
  @DisplayName("UNKNOWN can only be resolved to COMPLETED or FAILED (never directly refunded)")
  void unknownOnlyResolvesOrFails() {
    assertLegal(() -> contextFor(PaymentStatus.UNKNOWN).markCompleted("resolved"));
    assertLegal(() -> contextFor(PaymentStatus.UNKNOWN).markFailed("resolved"));
    assertIllegal(() -> contextFor(PaymentStatus.UNKNOWN).markRefunded("never auto-refund"));
    assertIllegal(() -> contextFor(PaymentStatus.UNKNOWN).markSentToBiller("already sent"));
    assertIllegal(() -> contextFor(PaymentStatus.UNKNOWN).holdFunds("already held"));
  }

  @Test
  @DisplayName("FAILED can only be refunded (holds were already released)")
  void failedOnlyAllowsRefund() {
    assertLegal(() -> contextFor(PaymentStatus.FAILED).markRefunded("released to customer"));
    assertIllegal(() -> contextFor(PaymentStatus.FAILED).markCompleted("cannot complete"));
    assertIllegal(() -> contextFor(PaymentStatus.FAILED).markUnknown("cannot go unknown"));
    assertIllegal(() -> contextFor(PaymentStatus.FAILED).markSentToBiller("already sent"));
  }

  private List<Runnable> transitionsFromTerminal(PaymentStatus... statuses) {
    List<Runnable> transitions = new ArrayList<>();
    for (PaymentStatus status : statuses) {
      transitions.add(() -> contextFor(status).holdFunds("x"));
      transitions.add(() -> contextFor(status).reject("x"));
      transitions.add(() -> contextFor(status).markSentToBiller("x"));
      transitions.add(() -> contextFor(status).markCompleted("x"));
      transitions.add(() -> contextFor(status).markFailed("x"));
      transitions.add(() -> contextFor(status).markUnknown("x"));
      transitions.add(() -> contextFor(status).markRefunded("x"));
    }
    return transitions;
  }

  private PaymentStatus currentStatus(PaymentContext context) {
    return context.getStatus();
  }

  private static Instant unused() {
    return Instant.now();
  }
}
