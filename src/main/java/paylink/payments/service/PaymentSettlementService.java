package paylink.payments.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import paylink.payments.PaymentLookupPort;
import paylink.payments.PaymentNotFoundException;
import paylink.payments.entity.PaymentEntity;
import paylink.payments.event.PaymentCompletedEvent;
import paylink.payments.event.PaymentFailedEvent;
import paylink.payments.state.PaymentContext;
import paylink.payments.state.PaymentStateHistoryAppender;
import paylink.payments.state.PaymentStateRegistry;
import paylink.payments.state.PaymentStatus;
import paylink.wallet.service.WalletHoldAndCommissionService;
import paylink.wallet.service.WalletOperationResult;

@Service
public class PaymentSettlementService {

  private final PaymentLookupPort paymentLookupPort;
  private final PaymentStateRegistry stateRegistry;
  private final PaymentStateHistoryAppender historyAppender;
  private final WalletHoldAndCommissionService walletHoldAndCommissionService;
  private final ApplicationEventPublisher eventPublisher;

  public PaymentSettlementService(
      PaymentLookupPort paymentLookupPort,
      PaymentStateRegistry stateRegistry,
      PaymentStateHistoryAppender historyAppender,
      WalletHoldAndCommissionService walletHoldAndCommissionService,
      ApplicationEventPublisher eventPublisher) {
    this.paymentLookupPort = Objects.requireNonNull(paymentLookupPort);
    this.stateRegistry = Objects.requireNonNull(stateRegistry);
    this.historyAppender = Objects.requireNonNull(historyAppender);
    this.walletHoldAndCommissionService = Objects.requireNonNull(walletHoldAndCommissionService);
    this.eventPublisher = Objects.requireNonNull(eventPublisher);
  }

  @Transactional
  public void settlePaymentOutcome(
      String paymentRef,
      String walletCode,
      String agentWalletCode,
      BigDecimal totalAmount,
      BigDecimal feeAmount,
      String currency,
      String idempotencyKey,
      String billerCode,
      boolean confirmed,
      String reason) {
    settlePaymentOutcome(
        paymentRef,
        walletCode,
        null,
        agentWalletCode,
        totalAmount,
        feeAmount,
        currency,
        idempotencyKey,
        billerCode,
        confirmed,
        reason);
  }

  @Transactional
  public void settlePaymentOutcome(
      String paymentRef,
      String walletCode,
      Long agentId,
      String agentWalletCode,
      BigDecimal totalAmount,
      BigDecimal feeAmount,
      String currency,
      String idempotencyKey,
      String billerCode,
      boolean confirmed,
      String reason) {
    PaymentEntity payment =
        paymentLookupPort
            .loadPaymentWithLock(paymentRef)
            .orElseThrow(() -> new PaymentNotFoundException(paymentRef));

    // Guard against duplicate completion/failure if a retry and callback race
    if (payment.getStatus() == PaymentStatus.COMPLETED
        || payment.getStatus() == PaymentStatus.REFUNDED
        || payment.getStatus() == PaymentStatus.FAILED
        || payment.getStatus() == PaymentStatus.REJECTED) {
      return;
    }

    Long effectiveAgentId = agentId != null ? agentId : payment.getAgentId();
    PaymentContext context = new PaymentContext(payment, stateRegistry, historyAppender);
    Instant now = Instant.now();

    if (confirmed) {
      WalletOperationResult captureResult =
          walletHoldAndCommissionService.captureHoldWithAgentCommission(
              walletCode,
              agentWalletCode,
              effectiveAgentId,
              totalAmount,
              feeAmount,
              paymentRef + PaymentService.CAPTURE_TX_SUFFIX);
      context.markCompleted(reason + "; captured hold " + captureResult.transactionRef());
      eventPublisher.publishEvent(
          new PaymentCompletedEvent(
              paymentRef,
              idempotencyKey,
              payment.getWalletId(),
              walletCode,
              agentWalletCode,
              billerCode,
              totalAmount,
              feeAmount,
              currency,
              captureResult.transactionRef(),
              now));
    } else {
      walletHoldAndCommissionService.releaseHold(
          walletCode, totalAmount, paymentRef + PaymentService.RELEASE_TX_SUFFIX);
      context.markFailed(reason + "; hold released under ref " + paymentRef);
      context.markRefunded("Hold released to wallet under ref " + paymentRef);
      eventPublisher.publishEvent(
          new PaymentFailedEvent(
              paymentRef,
              idempotencyKey,
              payment.getWalletId(),
              walletCode,
              billerCode,
              totalAmount,
              currency,
              true,
              reason,
              now));
    }
  }
}
