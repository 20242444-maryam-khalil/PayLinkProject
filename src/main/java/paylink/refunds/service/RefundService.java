package paylink.refunds.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import paylink.accounts.entity.UserEntity;
import paylink.admin.service.AuditLogService;
import paylink.payments.PaymentLookupPort;
import paylink.payments.PaymentNotFoundException;
import paylink.payments.entity.PaymentEntity;
import paylink.payments.state.PaymentContext;
import paylink.payments.state.PaymentStateHistoryAppender;
import paylink.payments.state.PaymentStateRegistry;
import paylink.payments.state.PaymentStatus;
import paylink.refunds.RefundRequestEntity;
import paylink.refunds.RefundRequestRepository;
import paylink.refunds.RefundStatus;
import paylink.refunds.dto.CreateRefundRequest;
import paylink.refunds.dto.RefundResponse;
import paylink.refunds.dto.ReviewRefundRequest;

@Service
public class RefundService {

  private final RefundRequestRepository refundRequestRepository;
  private final PaymentLookupPort paymentLookupPort;
  private final PaymentStateRegistry stateRegistry;
  private final PaymentStateHistoryAppender historyAppender;
  private final WalletRefundPort walletRefundPort;
  private final AuditLogService auditLogService;
  private final ReviewerLookupPort reviewerLookupPort;

  public RefundService(
      RefundRequestRepository refundRequestRepository,
      PaymentLookupPort paymentLookupPort,
      PaymentStateRegistry stateRegistry,
      PaymentStateHistoryAppender historyAppender,
      WalletRefundPort walletRefundPort,
      AuditLogService auditLogService,
      ReviewerLookupPort reviewerLookupPort) {
    this.refundRequestRepository =
        Objects.requireNonNull(refundRequestRepository, "refundRequestRepository must not be null");
    this.paymentLookupPort =
        Objects.requireNonNull(paymentLookupPort, "paymentLookupPort must not be null");
    this.stateRegistry = Objects.requireNonNull(stateRegistry, "stateRegistry must not be null");
    this.historyAppender =
        Objects.requireNonNull(historyAppender, "historyAppender must not be null");
    this.walletRefundPort =
        Objects.requireNonNull(walletRefundPort, "walletRefundPort must not be null");
    this.auditLogService =
        Objects.requireNonNull(auditLogService, "auditLogService must not be null");
    this.reviewerLookupPort =
        Objects.requireNonNull(reviewerLookupPort, "reviewerLookupPort must not be null");
  }

  @Transactional
  public RefundResponse createRefundRequest(String paymentRef, CreateRefundRequest request) {
    Objects.requireNonNull(request, "request must not be null");

    PaymentEntity payment =
        paymentLookupPort
            .findByPaymentRef(paymentRef)
            .orElseThrow(() -> new PaymentNotFoundException(paymentRef));

    if (payment.getStatus() != PaymentStatus.COMPLETED) {
      throw new IllegalStateException(
          "Refund requests are only allowed for COMPLETED payments; current status is "
              + payment.getStatus());
    }

    if (refundRequestRepository.existsByPaymentRefAndStatus(paymentRef, RefundStatus.PENDING)) {
      throw new IllegalStateException(
          "A pending refund request already exists for payment " + paymentRef);
    }

    RefundRequestEntity entity =
        new RefundRequestEntity(
            payment.getId(),
            payment.getPaymentRef(),
            payment.getWalletId(),
            payment.getTotalAmount(),
            payment.getCurrency(),
            request.requestedBy(),
            request.reason());

    RefundRequestEntity saved = refundRequestRepository.saveAndFlush(entity);
    return RefundResponse.fromEntity(saved);
  }

  @Transactional
  public RefundResponse approveRefund(UUID refundId, ReviewRefundRequest request) {
    Objects.requireNonNull(request, "request must not be null");

    RefundRequestEntity refund =
        refundRequestRepository
            .findById(refundId)
            .orElseThrow(
                () -> new IllegalArgumentException("Refund request not found: " + refundId));

    // Lock the payment row first so concurrent approvals or retries serialize on it
    PaymentEntity payment =
        paymentLookupPort
            .loadPaymentWithLock(refund.getPaymentRef())
            .orElseThrow(() -> new PaymentNotFoundException(refund.getPaymentRef()));

    // Re-verify state under the lock in case another transaction already settled/refunded it
    if (payment.getStatus() != PaymentStatus.COMPLETED) {
      throw new IllegalStateException(
          "Cannot approve refund for payment "
              + payment.getPaymentRef()
              + " when status is "
              + payment.getStatus());
    }

    UserEntity reviewer = resolveReviewer(request.reviewerId());
    PaymentStatus beforeStatus = payment.getStatus();

    Instant now = Instant.now();
    refund.approve(request.reviewerId(), request.note(), now);
    refundRequestRepository.saveAndFlush(refund);

    // 1. Move payment COMPLETED -> REFUNDED via PaymentContext (appends state history)
    PaymentContext context = new PaymentContext(payment, stateRegistry, historyAppender);
    String note = request.note() != null ? request.note() : "Refund approved";
    context.markRefunded("Refund approved by " + request.reviewerId() + ": " + note);

    // 2. Credit wallet via ledger entry within the same transaction. The wallet is identified by
    // the walletCode stored on the payment; the wallet UUID the old code passed could not be
    // resolved to a wallet row (wallets are keyed by BIGSERIAL id / walletCode).
    walletRefundPort.creditRefund(
        payment.getWalletCode(),
        refund.getRefundAmount(),
        refund.getCurrency(),
        refund.getPaymentRef(),
        "Refund " + refund.getId() + " approved by " + request.reviewerId());

    // 3. Record audit log entry in the same transaction
    auditLogService.record(
        reviewer,
        "REFUND_APPROVED",
        "REFUND_REQUEST",
        refund.getId().toString(),
        "{\"paymentStatus\":\"" + beforeStatus + "\",\"refundStatus\":\"PENDING\"}",
        "{\"paymentStatus\":\""
            + payment.getStatus()
            + "\",\"refundStatus\":\"APPROVED\",\"amount\":\""
            + refund.getRefundAmount()
            + "\"}");

    return RefundResponse.fromEntity(refund);
  }

  @Transactional
  public RefundResponse rejectRefund(UUID refundId, ReviewRefundRequest request) {
    Objects.requireNonNull(request, "request must not be null");

    RefundRequestEntity refund =
        refundRequestRepository
            .findById(refundId)
            .orElseThrow(
                () -> new IllegalArgumentException("Refund request not found: " + refundId));

    if (request.note() == null || request.note().isBlank()) {
      throw new IllegalArgumentException("Review note is required when rejecting a refund request");
    }

    UserEntity reviewer = resolveReviewer(request.reviewerId());

    Instant now = Instant.now();
    refund.reject(request.reviewerId(), request.note(), now);
    refundRequestRepository.saveAndFlush(refund);

    auditLogService.record(
        reviewer,
        "REFUND_REJECTED",
        "REFUND_REQUEST",
        refund.getId().toString(),
        "{\"refundStatus\":\"PENDING\"}",
        "{\"refundStatus\":\"REJECTED\",\"note\":\"" + escapeJson(request.note()) + "\"}");

    return RefundResponse.fromEntity(refund);
  }

  public interface WalletRefundPort {
    void creditRefund(
        String walletCode,
        BigDecimal amount,
        String currency,
        String paymentRef,
        String description);
  }

  public interface ReviewerLookupPort {
    UserEntity findReviewer(String reviewerId);
  }

  private UserEntity resolveReviewer(String reviewerId) {
    if (reviewerId == null || reviewerId.isBlank()) {
      throw new IllegalArgumentException("reviewerId must not be blank");
    }
    return reviewerLookupPort.findReviewer(reviewerId);
  }

  private String escapeJson(String value) {
    return value.replace("\\", "\\\\").replace("\"", "\\\"");
  }
}
