package paylink.payments.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import paylink.admin.service.AuditLogService;
import paylink.fees.strategy.FeeStrategyResolver;
import paylink.payments.PaymentLookupPort;
import paylink.payments.PaymentNotFoundException;
import paylink.payments.entity.PaymentEntity;
import paylink.payments.repository.PaymentStateHistoryRepository;
import paylink.payments.service.PaymentService;
import paylink.payments.service.PaymentService.PaymentProcessResult;
import paylink.payments.service.PaymentService.ProcessPaymentCommand;
import paylink.payments.service.PaymentSettlementService;
import paylink.payments.state.PaymentStatus;
import paylink.refunds.dto.PaymentHistoryEntryDto;

@RestController
@RequestMapping("/api/payments")
@Tag(name = "Payments", description = "Payment orchestration, status, history, and reconciliation")
public class PaymentController {

  public record InitiatePaymentRequest(
      @NotBlank @Size(max = 64) String paymentRef,
      @NotBlank @Size(max = 64) String requestHash,
      @NotNull UUID accountId,
      @NotNull UUID walletId,
      @NotBlank String walletCode,
      Long agentId,
      String agentWalletCode,
      @NotBlank String billerCode,
      @NotBlank String billerAccountRef,
      @NotNull @DecimalMin("0.01") BigDecimal billAmount,
      /** Ignored when feePolicyCode is given: the fee is then computed server-side. */
      @NotNull @DecimalMin("0.00") BigDecimal feeAmount,
      @NotBlank @Size(min = 3, max = 3) String currency,
      /**
       * Optional fee policy (Member 1's fee strategies). When present the fee is recalculated on
       * the server from the policy and the client-supplied feeAmount is ignored, so a caller can
       * never choose their own fee.
       */
      @Size(max = 64) String feePolicyCode,
      Instant evaluatedAt) {}

  public record PaymentStatusResponse(
      String paymentRef,
      PaymentStatus status,
      BigDecimal billAmount,
      BigDecimal feeAmount,
      BigDecimal totalAmount,
      String currency,
      int retryCount,
      String failureReason,
      Instant updatedAt) {
    public static PaymentStatusResponse fromEntity(PaymentEntity p) {
      return new PaymentStatusResponse(
          p.getPaymentRef(),
          p.getStatus(),
          p.getBillAmount(),
          p.getFeeAmount(),
          p.getTotalAmount(),
          p.getCurrency(),
          p.getRetryCount(),
          p.getFailureReason(),
          p.getUpdatedAt());
    }
  }

  public record ReconcilePaymentRequest(
      @NotBlank String outcome, // CONFIRMED or REFUSED
      @NotBlank String reviewerId,
      String note) {}

  private final PaymentService paymentService;
  private final PaymentLookupPort paymentLookupPort;
  private final PaymentStateHistoryRepository historyRepository;
  private final PaymentSettlementService settlementService;
  private final FeeStrategyResolver feeStrategyResolver;
  private final AuditLogService auditLogService;

  public PaymentController(
      PaymentService paymentService,
      PaymentLookupPort paymentLookupPort,
      PaymentStateHistoryRepository historyRepository,
      PaymentSettlementService settlementService,
      FeeStrategyResolver feeStrategyResolver,
      AuditLogService auditLogService) {
    this.paymentService = paymentService;
    this.paymentLookupPort = paymentLookupPort;
    this.historyRepository = historyRepository;
    this.settlementService = settlementService;
    this.feeStrategyResolver = feeStrategyResolver;
    this.auditLogService = auditLogService;
  }

  @PostMapping
  @Operation(summary = "Initiate a bill payment with idempotency, fraud checks, and wallet hold")
  @ApiResponses({
    @ApiResponse(responseCode = "201", description = "Payment processed"),
    @ApiResponse(responseCode = "409", description = "Idempotency conflict"),
    @ApiResponse(responseCode = "422", description = "Invalid state transition")
  })
  public ResponseEntity<PaymentProcessResult> initiatePayment(
      @RequestHeader("Idempotency-Key") @NotBlank String idempotencyKey,
      @Valid @RequestBody InitiatePaymentRequest req) {
    BigDecimal feeAmount = resolveFeeAmount(req);

    ProcessPaymentCommand cmd =
        new ProcessPaymentCommand(
            req.paymentRef(),
            idempotencyKey,
            req.requestHash(),
            req.accountId(),
            req.walletId(),
            req.walletCode(),
            req.agentId(),
            req.agentWalletCode(),
            req.billerCode(),
            req.billerAccountRef(),
            req.billAmount(),
            feeAmount,
            req.currency(),
            req.evaluatedAt() != null ? req.evaluatedAt() : Instant.now());

    PaymentProcessResult result = paymentService.processPayment(cmd);
    return ResponseEntity.status(HttpStatus.CREATED).body(result);
  }

  /**
   * The fee is computed server-side from the fee policy when a policy code is supplied; the raw
   * client value is only a fallback. Fraud inputs are NOT taken from the request any more: the
   * service loads tier, block state, spend today and recent payments from persistence.
   */
  private BigDecimal resolveFeeAmount(InitiatePaymentRequest req) {
    if (req.feePolicyCode() != null && !req.feePolicyCode().isBlank()) {
      return feeStrategyResolver.calculateForPolicy(req.feePolicyCode(), req.billAmount());
    }
    return req.feeAmount();
  }

  @GetMapping("/{paymentRef}")
  @Operation(summary = "Get current payment status by payment reference")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Payment status returned"),
    @ApiResponse(responseCode = "404", description = "Payment not found")
  })
  public ResponseEntity<PaymentStatusResponse> getStatus(@PathVariable String paymentRef) {
    PaymentEntity payment =
        paymentLookupPort
            .findByPaymentRef(paymentRef)
            .orElseThrow(() -> new PaymentNotFoundException(paymentRef));
    return ResponseEntity.ok(PaymentStatusResponse.fromEntity(payment));
  }

  @GetMapping("/{paymentRef}/history")
  @Operation(summary = "Get ordered state transition history for a payment")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "State history returned"),
    @ApiResponse(responseCode = "404", description = "Payment not found")
  })
  public ResponseEntity<List<PaymentHistoryEntryDto>> getHistory(@PathVariable String paymentRef) {
    paymentLookupPort
        .findByPaymentRef(paymentRef)
        .orElseThrow(() -> new PaymentNotFoundException(paymentRef));
    List<PaymentHistoryEntryDto> history =
        historyRepository.findByPaymentRefOrderByTransitionedAtAsc(paymentRef).stream()
            .map(PaymentHistoryEntryDto::fromEntity)
            .toList();
    return ResponseEntity.ok(history);
  }

  @PostMapping("/{paymentRef}/reconcile")
  @Operation(
      summary =
          "Apply an external reconciliation outcome (support call to the biller) to an UNKNOWN"
              + " payment; never auto-refunds")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Payment reconciled"),
    @ApiResponse(responseCode = "400", description = "Unknown outcome value (CONFIRMED/REFUSED)"),
    @ApiResponse(responseCode = "404", description = "Payment not found"),
    @ApiResponse(responseCode = "422", description = "Payment is not UNKNOWN")
  })
  public ResponseEntity<PaymentStatusResponse> reconcile(
      @PathVariable String paymentRef, @Valid @RequestBody ReconcilePaymentRequest req) {
    PaymentEntity payment =
        paymentLookupPort
            .findByPaymentRef(paymentRef)
            .orElseThrow(() -> new PaymentNotFoundException(paymentRef));

    if (payment.getStatus() != PaymentStatus.UNKNOWN) {
      throw new IllegalStateException(
          "Only UNKNOWN payments can be reconciled; current status is " + payment.getStatus());
    }

    String outcome = req.outcome() == null ? "" : req.outcome().trim().toUpperCase(Locale.ROOT);
    boolean confirmed;
    switch (outcome) {
      case "CONFIRMED" -> confirmed = true;
      case "REFUSED" -> confirmed = false;
      default ->
          throw new IllegalArgumentException(
              "Reconciliation outcome must be CONFIRMED or REFUSED, got: " + req.outcome());
    }

    // Phase 2 gap: this endpoint previously validated the status and then did nothing. It now
    // settles the payment through PaymentSettlementService (captures or releases the held funds,
    // records agent commission, appends state history) and writes an audit entry.
    String reason =
        "Manual reconciliation by "
            + req.reviewerId()
            + (req.note() != null && !req.note().isBlank() ? ": " + req.note() : "");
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
        confirmed,
        reason);

    auditLogService.record(
        null,
        "SUPPORT",
        confirmed ? "MANUAL_RECONCILIATION_CONFIRMED" : "MANUAL_RECONCILIATION_REFUSED",
        "PAYMENT",
        payment.getPaymentRef(),
        "{\"fromStatus\":\"UNKNOWN\",\"toStatus\":\""
            + (confirmed ? "COMPLETED" : "FAILED")
            + "\",\"reviewer\":\""
            + req.reviewerId()
            + "\"}");

    PaymentEntity refreshed =
        paymentLookupPort
            .findByPaymentRef(paymentRef)
            .orElseThrow(() -> new PaymentNotFoundException(paymentRef));
    return ResponseEntity.ok(PaymentStatusResponse.fromEntity(refreshed));
  }
}
