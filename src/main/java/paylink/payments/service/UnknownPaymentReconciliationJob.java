package paylink.payments.service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import paylink.payments.PaymentLookupPort;
import paylink.payments.entity.PaymentEntity;
import paylink.payments.service.PaymentService.BillerOutcome;
import paylink.payments.service.PaymentService.BillerPaymentResponse;
import paylink.payments.service.PaymentService.BillerPort;
import paylink.payments.state.PaymentStatus;

@Component
public class UnknownPaymentReconciliationJob {

  private static final Logger log = LoggerFactory.getLogger(UnknownPaymentReconciliationJob.class);

  public static final List<Duration> RETRY_DELAYS =
      List.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(15));

  private final UnknownPaymentLookupPort unknownPaymentLookupPort;
  private final PaymentLookupPort paymentLookupPort;
  private final BillerPort billerPort;
  private final PaymentSettlementService settlementService;

  /**
   * Spring proxy of this bean. A call to this.reconcileSinglePayment(...) from the scheduled method
   * bypasses the proxy, so @Transactional (and the pessimistic row lock in loadPaymentWithLock)
   * would never apply. Null when the job is built by hand in a unit test.
   */
  @Autowired @Lazy private UnknownPaymentReconciliationJob self;

  public UnknownPaymentReconciliationJob(
      UnknownPaymentLookupPort unknownPaymentLookupPort,
      PaymentLookupPort paymentLookupPort,
      BillerPort billerPort,
      PaymentSettlementService settlementService) {
    this.unknownPaymentLookupPort = Objects.requireNonNull(unknownPaymentLookupPort);
    this.paymentLookupPort = Objects.requireNonNull(paymentLookupPort);
    this.billerPort = Objects.requireNonNull(billerPort);
    this.settlementService = Objects.requireNonNull(settlementService);
  }

  @Scheduled(fixedDelayString = "${paylink.reconciliation.unknown-poll-ms:10000}")
  public void pollDueUnknownPayments() {
    Instant now = Instant.now();
    List<PaymentEntity> duePayments =
        unknownPaymentLookupPort.findUnknownPaymentsDueBefore(PaymentStatus.UNKNOWN, now);
    for (PaymentEntity candidate : duePayments) {
      try {
        (self != null ? self : this).reconcileSinglePayment(candidate.getPaymentRef(), now);
      } catch (RuntimeException ex) {
        log.warn(
            "Failed scheduled reconciliation attempt for paymentRef={}",
            candidate.getPaymentRef(),
            ex);
      }
    }
  }

  @Transactional
  public void reconcileSinglePayment(String paymentRef, Instant now) {
    PaymentEntity payment = paymentLookupPort.loadPaymentWithLock(paymentRef).orElse(null);
    if (payment == null || payment.getStatus() != PaymentStatus.UNKNOWN) {
      return;
    }

    Instant scheduledAt = payment.getNextRetryAt();
    if (scheduledAt != null && now.isBefore(scheduledAt)) {
      return;
    }

    int attemptIndex = payment.getRetryCount();
    if (attemptIndex >= RETRY_DELAYS.size()) {
      // Exhausted 1m, 5m, 15m automated retries: keep status UNKNOWN and funds held for
      // manual/daily
      // reconciliation; never auto-refund.
      return;
    }

    BillerPaymentResponse response;
    try {
      response = billerPort.queryPaymentStatus(payment.getPaymentRef(), payment.getBillerCode());
    } catch (TimeoutException ex) {
      response = new BillerPaymentResponse(BillerOutcome.TIMEOUT, "Retry status query timed out");
    }

    BillerOutcome outcome = response != null ? response.outcome() : BillerOutcome.TIMEOUT;
    String detail = response != null ? response.message() : "No response from biller";

    if (outcome == BillerOutcome.CONFIRMED) {
      settlementService.settlePaymentOutcome(
          payment.getPaymentRef(),
          payment.getWalletCode(),
          payment.getAgentId(),
          payment.getAgentWalletCode(),
          payment.getTotalAmount(),
          payment.getFeeAmount(),
          payment.getCurrency(),
          payment.getIdempotencyKey(),
          payment.getBillerCode(),
          true,
          "Confirmed on retry #" + (attemptIndex + 1) + ": " + detail);
      payment.setNextRetryAt(null);
      return;
    }

    if (outcome == BillerOutcome.REFUSED) {
      settlementService.settlePaymentOutcome(
          payment.getPaymentRef(),
          payment.getWalletCode(),
          payment.getAgentId(),
          payment.getAgentWalletCode(),
          payment.getTotalAmount(),
          payment.getFeeAmount() != null ? payment.getFeeAmount() : BigDecimal.ZERO,
          payment.getCurrency(),
          payment.getIdempotencyKey(),
          payment.getBillerCode(),
          false,
          "Refused on retry #" + (attemptIndex + 1) + ": " + detail);
      payment.setNextRetryAt(null);
      return;
    }

    // Still UNKNOWN / timed out: keep funds held, increment retryCount, schedule next delay
    int nextAttempt = attemptIndex + 1;
    payment.setRetryCount(nextAttempt);
    Instant baseTime = payment.getUpdatedAt() != null ? payment.getUpdatedAt() : now;
    if (nextAttempt < RETRY_DELAYS.size()) {
      payment.setNextRetryAt(baseTime.plus(RETRY_DELAYS.get(nextAttempt)));
    } else {
      payment.setNextRetryAt(null);
    }
    payment.setUpdatedAt(now);
  }

  public interface UnknownPaymentLookupPort {
    List<PaymentEntity> findUnknownPaymentsDueBefore(PaymentStatus status, Instant cutoff);
  }
}
