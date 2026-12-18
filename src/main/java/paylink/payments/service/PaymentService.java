package paylink.payments.service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import paylink.fraud.FraudCheckResult;
import paylink.fraud.FraudRequestBuilder;
import paylink.payments.entity.PaymentEntity;
import paylink.payments.event.PaymentCompletedEvent;
import paylink.payments.event.PaymentFailedEvent;
import paylink.payments.event.PaymentProcessingEvent;
import paylink.payments.idempotency.IdempotencyRecordEntity;
import paylink.payments.idempotency.IdempotencyService;
import paylink.payments.repository.PaymentRepository;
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

  /**
   * The wallet ledger stores one immutable transaction per operation and transaction_ref is UNIQUE.
   * Phase 2 bug: hold, capture and release all used the plain paymentRef, so the second insert
   * violated the constraint and a successful payment could never be captured. Each operation now
   * gets a distinct suffixed ref, and the support search joins all of them.
   */
  /**
   * Biller calls run on their own daemon threads so the 10 second timeout of the student brief
   * (section 2.6) is really enforced here, instead of trusting every adapter to time out by itself
   * (ElectroCo answering in 12 seconds must give UNKNOWN, hard case 2).
   */
  private static final ExecutorService BILLER_CALLS =
      Executors.newCachedThreadPool(
          runnable -> {
            Thread thread = new Thread(runnable, "biller-call");
            thread.setDaemon(true);
            return thread;
          });

  public static final String HOLD_TX_SUFFIX = "-H";

  public static final String CAPTURE_TX_SUFFIX = "-C";
  public static final String RELEASE_TX_SUFFIX = "-R";

  private final IdempotencyService idempotencyService;
  private final FraudRequestBuilder fraudRequestBuilder;
  private final WalletHoldAndCommissionService walletHoldAndCommissionService;
  private final PaymentStateRegistry stateRegistry;
  private final PaymentStateHistoryAppender historyAppender;
  private final BillerPort billerPort;
  private final ApplicationEventPublisher eventPublisher;
  private final PaymentRepository paymentRepository;

  public PaymentService(
      IdempotencyService idempotencyService,
      FraudRequestBuilder fraudRequestBuilder,
      WalletHoldAndCommissionService walletHoldAndCommissionService,
      PaymentStateRegistry stateRegistry,
      PaymentStateHistoryAppender historyAppender,
      BillerPort billerPort,
      ApplicationEventPublisher eventPublisher,
      PaymentRepository paymentRepository) {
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
    this.paymentRepository =
        Objects.requireNonNull(paymentRepository, "paymentRepository must not be null");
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

    // Step 1: Build FraudCheckRequest from DB state, run FraudCheckChain, and enforce the 10m
    // velocity block. The client never supplies fraud inputs; they are loaded from persistence.
    // This runs BEFORE the payment row is saved: the velocity rule is "more than 5 payments in 60
    // seconds", so the payment being evaluated must not count itself (otherwise the 5th payment
    // would already be blocked).
    BigDecimal totalAmount = cmd.billAmount().add(cmd.feeAmount());
    FraudCheckResult fraudResult =
        fraudRequestBuilder.evaluateAndEnforceVelocityBlock(
            cmd.accountId(), cmd.walletId(), totalAmount, cmd.currency(), cmd.evaluatedAt());

    // Step 2: Create and PERSIST the payment as INITIATED.
    // Phase 2 bug: the payment row was never saved, so status, support search, refunds and the
    // reconciliation job all read from an empty table.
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
    payment.setWalletCode(cmd.walletCode());
    payment.setAgentWalletCode(cmd.agentWalletCode());
    payment.setAccountId(cmd.accountId());
    payment = paymentRepository.save(payment);

    PaymentContext context = new PaymentContext(payment, stateRegistry, historyAppender);

    if (!fraudResult.approved()) {
      String reason = fraudResult.reasonCode() + ": " + fraudResult.reasonMessage();
      payment.setFailureReason(reason);
      context.reject(reason);
      return storeAndReturn(
          cmd, payment, "Rejected by fraud checks: " + fraudResult.reasonMessage());
    }

    // Step 3: Hold funds using a suffixed transaction ref; reject cleanly on insufficient funds
    // or wallet state errors.
    try {
      walletHoldAndCommissionService.holdFunds(
          cmd.walletCode(), totalAmount, cmd.paymentRef() + HOLD_TX_SUFFIX);
    } catch (IllegalStateException ex) {
      String reason = "INSUFFICIENT_FUNDS: " + ex.getMessage();
      payment.setFailureReason(reason);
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
                cmd.paymentRef() + CAPTURE_TX_SUFFIX);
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
        walletHoldAndCommissionService.releaseHold(
            cmd.walletCode(), totalAmount, cmd.paymentRef() + RELEASE_TX_SUFFIX);
        String reason = "Biller refused payment: " + billerResponse.message();
        payment.setFailureReason(reason);
        context.markFailed(reason + "; hold released under ref " + cmd.paymentRef());
        // Brief 2.5: Failed -> Refunded once the hold is released back to the wallet.
        context.markRefunded("Hold released to wallet under ref " + cmd.paymentRef());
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
      case ACCEPTED -> {
        // Asynchronous biller (TopUpNet): the payment stays SENT_TO_BILLER with funds held until
        // the biller's callback confirms or refuses it (FR-14).
        message = "Payment accepted by biller; waiting for asynchronous confirmation";
      }
      case TIMEOUT -> {
        // FR-13 / hard case 2: on timeout the payment becomes UNKNOWN, money stays held, and the
        // 1m/5m/15m re-query schedule starts. It is NEVER auto-refunded. next_retry_at is now
        // persisted on the payment so the reconciliation job actually picks it up.
        Instant timeoutAt = Instant.now();
        List<Instant> scheduledRetries =
            UNKNOWN_RETRY_DELAYS.stream().map(timeoutAt::plus).toList();
        Instant firstRetryAt = scheduledRetries.get(0);
        String processingMessage =
            "Payment is still being processed after 10s biller timeout; funds remain held; next retry at "
                + firstRetryAt;
        payment.setNextRetryAt(firstRetryAt);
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
                timeoutAt));
      }
      default ->
          throw new IllegalStateException("Unexpected biller outcome: " + billerResponse.outcome());
    }

    return storeAndReturn(cmd, payment, message);
  }

  private BillerPaymentResponse invokeBillerWithTimeout(ProcessPaymentCommand cmd) {
    BillerPaymentRequest request =
        new BillerPaymentRequest(
            cmd.paymentRef(),
            cmd.billerCode(),
            cmd.billerAccountRef(),
            cmd.billAmount(),
            cmd.currency(),
            BILLER_TIMEOUT);
    Future<BillerPaymentResponse> call =
        BILLER_CALLS.submit(() -> billerPort.submitPayment(request));
    try {
      BillerPaymentResponse response = call.get(BILLER_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
      return response != null
          ? response
          : new BillerPaymentResponse(BillerOutcome.TIMEOUT, "Empty biller response");
    } catch (TimeoutException ex) {
      call.cancel(true);
      return timeoutResponse();
    } catch (ExecutionException ex) {
      // The adapter itself may also report a timeout.
      if (ex.getCause() instanceof TimeoutException) {
        return timeoutResponse();
      }
      if (ex.getCause() instanceof RuntimeException runtime) {
        throw runtime;
      }
      throw new IllegalStateException("Biller call failed", ex.getCause());
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      call.cancel(true);
      return timeoutResponse();
    }
  }

  private static BillerPaymentResponse timeoutResponse() {
    return new BillerPaymentResponse(
        BillerOutcome.TIMEOUT, "Biller timed out after " + BILLER_TIMEOUT.toSeconds() + "s");
  }

  private PaymentProcessResult storeAndReturn(
      ProcessPaymentCommand cmd, PaymentEntity payment, String message) {
    paymentRepository.save(payment);
    idempotencyService.complete(
        cmd.idempotencyKey(),
        cmd.requestHash(),
        payment.getPaymentRef(),
        payment.getStatus(),
        message);
    return new PaymentProcessResult(payment.getPaymentRef(), payment.getStatus(), false, message);
  }

  /**
   * All fraud inputs (tier, blocked state, spend today, recent payments) are loaded from
   * persistence by {@link FraudRequestBuilder}; the previous client-supplied copies were dead
   * fields that never influenced the decision, so they were removed.
   */
  public record ProcessPaymentCommand(
      String paymentRef,
      String idempotencyKey,
      String requestHash,
      UUID accountId,
      UUID walletId,
      String walletCode,
      Long agentId,
      String agentWalletCode,
      String billerCode,
      String billerAccountRef,
      BigDecimal billAmount,
      BigDecimal feeAmount,
      String currency,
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
    TIMEOUT,
    /** Asynchronous biller (TopUpNet): accepted now, final result arrives by callback. */
    ACCEPTED
  }

  public record BillerPaymentResponse(BillerOutcome outcome, String message) {}
}
