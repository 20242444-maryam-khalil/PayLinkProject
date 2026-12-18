package paylink.payments;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import paylink.payments.entity.PaymentEntity;
import paylink.payments.entity.PaymentStateHistoryEntity;
import paylink.payments.state.PaymentContext;
import paylink.payments.state.PaymentStateRegistry;
import paylink.payments.state.PaymentStatus;

class HardCase4PaymentConcurrencyTest {

  private static final BigDecimal WALLET_BALANCE = new BigDecimal("100.0000");
  private static final BigDecimal PAYMENT_AMOUNT = new BigDecimal("70.0000");

  @Test
  @DisplayName(
      "Hard Case #4 (Payment Flow): Two concurrent 70.0000 payments on 100.0000 balance yield one FUNDS_HELD and one REJECTED")
  void concurrentPaymentsCompeteForLimitedBalanceAndMarkCompetingPaymentRejected() {
    UUID walletId = UUID.randomUUID();
    PaymentStateRegistry stateRegistry = new PaymentStateRegistry();
    ThreadSafeHoldLedger holdLedger = new ThreadSafeHoldLedger(WALLET_BALANCE);

    List<PaymentStateHistoryEntity> historyA = new ArrayList<>();
    List<PaymentStateHistoryEntity> historyB = new ArrayList<>();

    PaymentEntity paymentA = newPayment("PAY-A", "IDEM-A", walletId, PAYMENT_AMOUNT);
    PaymentEntity paymentB = newPayment("PAY-B", "IDEM-B", walletId, PAYMENT_AMOUNT);

    PaymentContext contextA = newContext(paymentA, stateRegistry, historyA);
    PaymentContext contextB = newContext(paymentB, stateRegistry, historyB);

    assertTimeoutPreemptively(
        Duration.ofSeconds(10),
        () -> {
          CountDownLatch readyLatch = new CountDownLatch(2);
          CountDownLatch startLatch = new CountDownLatch(1);

          ExecutorService executor = Executors.newFixedThreadPool(2);
          try {
            Future<PaymentStatus> futureA =
                executor.submit(
                    attemptPaymentHold(
                        readyLatch,
                        startLatch,
                        holdLedger,
                        paymentA,
                        contextA,
                        historyA,
                        "HOLD-PAY-A"));
            Future<PaymentStatus> futureB =
                executor.submit(
                    attemptPaymentHold(
                        readyLatch,
                        startLatch,
                        holdLedger,
                        paymentB,
                        contextB,
                        historyB,
                        "HOLD-PAY-B"));

            assertTrue(readyLatch.await(5, TimeUnit.SECONDS));
            startLatch.countDown();

            PaymentStatus statusA = futureA.get(5, TimeUnit.SECONDS);
            PaymentStatus statusB = futureB.get(5, TimeUnit.SECONDS);

            List<PaymentStatus> finalStatuses = List.of(statusA, statusB);
            long heldCount =
                finalStatuses.stream().filter(s -> s == PaymentStatus.FUNDS_HELD).count();
            long rejectedCount =
                finalStatuses.stream().filter(s -> s == PaymentStatus.REJECTED).count();

            assertEquals(1L, heldCount, "Exactly one payment should advance to FUNDS_HELD");
            assertEquals(1L, rejectedCount, "Competing payment should transition to REJECTED");

            assertTrue(
                holdLedger.availableBalance().compareTo(BigDecimal.ZERO) >= 0,
                "Available balance must never go negative");
            assertEquals(
                0,
                new BigDecimal("30.0000").compareTo(holdLedger.availableBalance()),
                "Remaining available balance should be 30.0000");
            assertEquals(
                0,
                PAYMENT_AMOUNT.compareTo(holdLedger.pendingBalance()),
                "Pending balance should equal the single held amount of 70.0000");

            PaymentEntity rejectedPayment =
                paymentA.getStatus() == PaymentStatus.REJECTED ? paymentA : paymentB;
            List<PaymentStateHistoryEntity> rejectedHistory =
                paymentA.getStatus() == PaymentStatus.REJECTED ? historyA : historyB;

            assertCompetingPaymentRejectedWithoutExtraHold(rejectedPayment, rejectedHistory);
          } finally {
            executor.shutdownNow();
          }
        });
  }

  static void assertCompetingPaymentRejectedWithoutExtraHold(
      PaymentEntity rejectedPayment, List<PaymentStateHistoryEntity> history) {
    assertNotNull(rejectedPayment);
    assertEquals(PaymentStatus.REJECTED, rejectedPayment.getStatus());
    assertTrue(rejectedPayment.getStatus().isTerminal());
    assertNotNull(rejectedPayment.getFailureReason());
    assertTrue(
        rejectedPayment.getFailureReason().toLowerCase().contains("insufficient")
            || rejectedPayment.getFailureReason().toLowerCase().contains("hold"));

    assertTrue(
        history.stream().anyMatch(h -> h.getToState() == PaymentStatus.REJECTED),
        "State history must record transition to REJECTED");
  }

  private Callable<PaymentStatus> attemptPaymentHold(
      CountDownLatch readyLatch,
      CountDownLatch startLatch,
      ThreadSafeHoldLedger holdLedger,
      PaymentEntity payment,
      PaymentContext context,
      List<PaymentStateHistoryEntity> historySink,
      String holdRef) {
    return () -> {
      readyLatch.countDown();
      if (!startLatch.await(5, TimeUnit.SECONDS)) {
        rejectPayment(payment, historySink, "Timed out waiting for concurrent test start");
        return payment.getStatus();
      }
      try {
        holdLedger.placeHold(payment.getTotalAmount(), holdRef);
        context.holdFunds("Funds held for " + holdRef);
      } catch (IllegalStateException ex) {
        rejectPayment(
            payment, historySink, "Insufficient available balance for hold: " + ex.getMessage());
      }
      return payment.getStatus();
    };
  }

  private void rejectPayment(
      PaymentEntity payment, List<PaymentStateHistoryEntity> historySink, String reason) {
    PaymentStatus previous = payment.getStatus();
    payment.setFailureReason(reason);
    payment.setStatus(PaymentStatus.REJECTED);
    historySink.add(
        new PaymentStateHistoryEntity(
            payment.getId(),
            payment.getPaymentRef(),
            previous,
            PaymentStatus.REJECTED,
            reason,
            Instant.now()));
  }

  private PaymentEntity newPayment(String ref, String idemKey, UUID walletId, BigDecimal amount) {
    BigDecimal fee = new BigDecimal("0.0000");
    return new PaymentEntity(
        ref, idemKey, walletId, "ELECTRO_CO", "CUST-1", amount, fee, amount, "EGP");
  }

  private PaymentContext newContext(
      PaymentEntity payment,
      PaymentStateRegistry registry,
      List<PaymentStateHistoryEntity> historySink) {
    return new PaymentContext(
        payment,
        registry,
        (entity, from, to, reason, at) -> {
          PaymentStateHistoryEntity entry =
              new PaymentStateHistoryEntity(
                  entity.getId(), entity.getPaymentRef(), from, to, reason, at);
          historySink.add(entry);
          return entry;
        });
  }

  private static final class ThreadSafeHoldLedger {
    private BigDecimal available;
    private BigDecimal pending = new BigDecimal("0.0000");
    private final AtomicReference<String> activeHoldRef = new AtomicReference<>();

    ThreadSafeHoldLedger(BigDecimal initialAvailable) {
      this.available = initialAvailable;
    }

    synchronized void placeHold(BigDecimal amount, String holdRef) {
      if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
        throw new IllegalArgumentException("Hold amount must be positive");
      }
      if (available.compareTo(amount) < 0) {
        throw new IllegalStateException("Insufficient available balance: " + available);
      }
      available = available.subtract(amount);
      pending = pending.add(amount);
      activeHoldRef.set(holdRef);
    }

    synchronized BigDecimal availableBalance() {
      return available;
    }

    synchronized BigDecimal pendingBalance() {
      return pending;
    }
  }
}
