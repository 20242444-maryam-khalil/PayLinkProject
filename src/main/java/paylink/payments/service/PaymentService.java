package paylink.payments.service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import paylink.fraud.AccountVerificationTier;
import paylink.fraud.FraudCheckResult;
import paylink.fraud.FraudRequestBuilder;
import paylink.payments.entity.PaymentEntity;
import paylink.payments.event.PaymentCompletedEvent;
import paylink.payments.event.PaymentFailedEvent;
import paylink.payments.event.PaymentProcessingEvent;
import paylink.payments.idempotency.IdempotencyRecordEntity;
import paylink.payments.idempotency.IdempotencyService;
import paylink.payments.state.PaymentContext;
import paylink.payments.state.PaymentStateHistoryAppender;
import paylink.payments.state.PaymentStateRegistry;
import paylink.payments.state.PaymentStatus;
import paylink.wallet.service.WalletHoldAndCommissionService;
import paylink.wallet.service.WalletOperationResult;

@Service
public class PaymentService {

  public static final Duration BILLER_TIMEOUT = Duration.ofSeconds(10);
  public static final List<Duration> UNKNOWN_RETRY_DELAYS =
      List.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(15));

  private final IdempotencyService idempotencyService;
  private final FraudRequestBuilder fraudRequestBuilder;
  private final WalletHoldAndCommissionService walletHoldAndCommissionService;
  private final PaymentStateRegistry stateRegistry;
  private final PaymentStateHistoryAppender historyAppender;
  private final BillerPort billerPort;
  private final ApplicationEventPublisher eventPublisher;

  public PaymentService(
      IdempotencyService idempotencyService,
      FraudRequestBuilder fraudRequestBuilder,
      WalletHoldAndCommissionService walletHoldAndCommissionService,
      PaymentStateRegistry stateRegistry,
      PaymentStateHistoryAppender historyAppender,
      BillerPort billerPort,
      ApplicationEventPublisher eventPublisher) {
    this.idempotencyService =
        Objects.requireNonNull(idempotencyService, "idempotencyService must not be null");
    this.fraudRequestBuilder =
        Objects.requireNonNull(fraudRequestBuilder, "fraudRequestBuilder must not be null");
    this.walletHoldAndCommissionService =
        Objects.requireNonNull(
            walletHoldAndCommissionService, "walletHoldAndCommissionService must not be null");
    this.stateRegistry = Objects.requireNonNull(stateRegistry, "stateRegistry must not be null");
    this.historyAppender =
        Objects.requireNonNull(historyAppender, "historyAppender must not be null");
    this.billerPort = Objects.requireNonNull(billerPort, "billerPort must not be null");
    this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher must not be null");
  }

  @Transactional
  public PaymentProcessResult processPayment(ProcessPaymentCommand cmd) {
    Objects.requireNonNull(cmd, "cmd must not be null");

    // Step 0: Reserve idempotency key BEFORE any side effects (or replay / throw 409)
    IdempotencyService.ReservationResult reservation =
        idempotencyService.reserveOrReplay(
            cmd.idempotencyKey(), cmd.requestHash(), cmd.paymentRef());
    if (!reservation.reserved()) {
      IdempotencyRecordEntity record = reservation.existingRecord();
      return new PaymentProcessResult(
          record.getPaymentRef(), record.getResponseStatus(), true, record.getResponsePayload());
    }

    // Step 1: Create payment as INITIATED
    BigDecimal totalAmount = cmd.billAmount().add(cmd.feeAmount());
    PaymentEntity payment =
        new PaymentEntity(
            cmd.paymentRef(),
            cmd.idempotencyKey(),
            cmd.walletId(),
            cmd.billerCode(),
            cmd.billerAccountRef(),
            cmd.billAmount(),
            cmd.feeAmount(),
            totalAmount,
            cmd.currency());
    payment.setAgentId(cmd.agentId());

    PaymentContext context = new PaymentContext(payment, stateRegistry, historyAppender);

    // Step 2: Build FraudCheckRequest from DB state, run FraudCheckChain, and enforce 10m velocity
    // block
    FraudCheckResult fraudResult =
        fraudRequestBuilder.evaluateAndEnforceVelocityBlock(
            cmd.accountId(), cmd.walletId(), totalAmount, cmd.currency(), cmd.evaluatedAt());
    if (!fraudResult.approved()) {
      String reason = fraudResult.reasonCode() + ": " + fraudResult.reasonMessage();
      context.reject(reason);
      return storeAndReturn(
          cmd, payment, "Rejected by fraud checks: " + fraudResult.reasonMessage());
    }

    // Step 3: Hold funds using paymentRef; reject cleanly on insufficient funds / wallet state
    // error
    try {
      walletHoldAndCommissionService.holdFunds(cmd.walletCode(), totalAmount, cmd.paymentRef());
    } catch (IllegalStateException ex) {
      String reason = "INSUFFICIENT_FUNDS: " + ex.getMessage();
      context.reject(reason);
      return storeAndReturn(cmd, payment, "Payment rejected: " + ex.getMessage());
    }
    context.holdFunds("Fraud checks passed and funds held under ref " + cmd.paymentRef());

    // Step 4: Transition to SENT_TO_BILLER and invoke BillerPort with 10s timeout semantics
    context.markSentToBiller("Dispatching payment to biller " + cmd.billerCode());
    BillerPaymentResponse billerResponse = invokeBillerWithTimeout(cmd);

    // Step 5: Handle confirm, refuse, or 10s timeout -> UNKNOWN + publish domain event
    Instant now = Instant.now();
    String message;
    switch (billerResponse.outcome()) {
      case CONFIRMED -> {
        WalletOperationResult captureResult =
            walletHoldAndCommissionService.captureHoldWithAgentCommission(
                cmd.walletCode(),
                cmd.agentWalletCode(),
                cmd.agentId(),
                totalAmount,
                cmd.feeAmount(),
                cmd.paymentRef());
        context.markCompleted(
            "Biller confirmed payment; captured hold " + captureResult.transactionRef());
        message = "Payment completed";
        eventPublisher.publishEvent(
            new PaymentCompletedEvent(
                cmd.paymentRef(),
                cmd.idempotencyKey(),
                cmd.walletId(),
                cmd.walletCode(),
                cmd.agentWalletCode(),
                cmd.billerCode(),
                totalAmount,
                cmd.feeAmount(),
                cmd.currency(),
                captureResult.transactionRef(),
                now));
      }
      case REFUSED -> {
        walletHoldAndCommissionService.releaseHold(cmd.walletCode(), totalAmount, cmd.paymentRef());
        String reason = "Biller refused payment: " + billerResponse.message();
        context.markFailed(reason + "; hold released under ref " + cmd.paymentRef());
        message = "Payment failed and hold released: " + billerResponse.message();
        eventPublisher.publishEvent(
            new PaymentFailedEvent(
                cmd.paymentRef(),
                cmd.idempotencyKey(),
                cmd.walletId(),
                cmd.walletCode(),
                cmd.billerCode(),
                totalAmount,
                cmd.currency(),
                true,
                reason,
                now));
      }
      case TIMEOUT -> {
        Instant timedOutAt = cmd.evaluatedAt() != null ? cmd.evaluatedAt() : now;
        List<Instant> scheduledRetries =
            UNKNOWN_RETRY_DELAYS.stream().map(timedOutAt::plus).toList();
        Instant firstRetryAt = scheduledRetries.get(0);
        String processingMessage =
            "Payment is still being processed after 10s biller timeout; funds remain held; next retry at "
                + firstRetryAt;
        context.markUnknown(processingMessage);
        message =
            "Payment status UNKNOWN after 10s timeout; funds remain held; retries scheduled at 1m, 5m, 15m";
        eventPublisher.publishEvent(
            new PaymentProcessingEvent(
                cmd.paymentRef(),
                cmd.idempotencyKey(),
                cmd.walletId(),
                cmd.walletCode(),
                cmd.billerCode(),
                totalAmount,
                cmd.currency(),
                firstRetryAt,
                scheduledRetries,
                processingMessage,
                timedOutAt));
      }
      default ->
          throw new IllegalStateException("Unexpected biller outcome: " + billerResponse.outcome());
    }

    return storeAndReturn(cmd, payment, message);
  }

  private BillerPaymentResponse invokeBillerWithTimeout(ProcessPaymentCommand cmd) {
    try {
      BillerPaymentResponse response =
          billerPort.submitPayment(
              new BillerPaymentRequest(
                  cmd.paymentRef(),
                  cmd.billerCode(),
                  cmd.billerAccountRef(),
                  cmd.billAmount(),
                  cmd.currency(),
                  BILLER_TIMEOUT));
      return response != null
          ? response
          : new BillerPaymentResponse(BillerOutcome.TIMEOUT, "Empty biller response");
    } catch (TimeoutException ex) {
      return new BillerPaymentResponse(
          BillerOutcome.TIMEOUT, "Biller timed out after " + BILLER_TIMEOUT.toSeconds() + "s");
    }
  }

  private PaymentProcessResult storeAndReturn(
      ProcessPaymentCommand cmd, PaymentEntity payment, String message) {
    idempotencyService.complete(
        cmd.idempotencyKey(),
        cmd.requestHash(),
        payment.getPaymentRef(),
        payment.getStatus(),
        message);
    return new PaymentProcessResult(payment.getPaymentRef(), payment.getStatus(), false, message);
  }

  public record ProcessPaymentCommand(
      String paymentRef,
      String idempotencyKey,
      String requestHash,
      UUID accountId,
      UUID walletId,
      String walletCode,
      Long agentId,
      String agentWalletCode,
      AccountVerificationTier verificationTier,
      boolean accountBlocked,
      String billerCode,
      String billerAccountRef,
      BigDecimal billAmount,
      BigDecimal feeAmount,
      String currency,
      BigDecimal spentTodayAmount,
      List<Instant> recentPaymentTimestamps,
      Instant evaluatedAt) {}

  public record PaymentProcessResult(
      String paymentRef, PaymentStatus status, boolean duplicate, String message) {}

  public interface BillerPort {
    BillerPaymentResponse submitPayment(BillerPaymentRequest request) throws TimeoutException;

    default BillerPaymentResponse queryPaymentStatus(String paymentRef, String billerCode)
        throws TimeoutException {
      return new BillerPaymentResponse(BillerOutcome.TIMEOUT, "Status still pending");
    }
  }

  public record BillerPaymentRequest(
      String paymentRef,
      String billerCode,
      String billerAccountRef,
      BigDecimal amount,
      String currency,
      Duration timeout) {}

  public enum BillerOutcome {
    CONFIRMED,
    REFUSED,
    TIMEOUT
  }

  public record BillerPaymentResponse(BillerOutcome outcome, String message) {}
}
