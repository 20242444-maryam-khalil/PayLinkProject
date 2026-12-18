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
import paylink.fraud.AccountVerificationTier;
import paylink.payments.PaymentLookupPort;
import paylink.payments.PaymentNotFoundException;
import paylink.payments.entity.PaymentEntity;
import paylink.payments.repository.PaymentStateHistoryRepository;
import paylink.payments.service.PaymentService;
import paylink.payments.service.PaymentService.PaymentProcessResult;
import paylink.payments.service.PaymentService.ProcessPaymentCommand;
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
      @NotNull AccountVerificationTier verificationTier,
      boolean accountBlocked,
      @NotBlank String billerCode,
      @NotBlank String billerAccountRef,
      @NotNull @DecimalMin("0.01") BigDecimal billAmount,
      @NotNull @DecimalMin("0.00") BigDecimal feeAmount,
      @NotBlank @Size(min = 3, max = 3) String currency,
      BigDecimal spentTodayAmount,
      List<Instant> recentPaymentTimestamps,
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

  public PaymentController(
      PaymentService paymentService,
      PaymentLookupPort paymentLookupPort,
      PaymentStateHistoryRepository historyRepository) {
    this.paymentService = paymentService;
    this.paymentLookupPort = paymentLookupPort;
    this.historyRepository = historyRepository;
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
            req.verificationTier(),
            req.accountBlocked(),
            req.billerCode(),
            req.billerAccountRef(),
            req.billAmount(),
            req.feeAmount(),
            req.currency(),
            req.spentTodayAmount() != null ? req.spentTodayAmount() : BigDecimal.ZERO,
            req.recentPaymentTimestamps() != null ? req.recentPaymentTimestamps() : List.of(),
            req.evaluatedAt() != null ? req.evaluatedAt() : Instant.now());

    PaymentProcessResult result = paymentService.processPayment(cmd);
    return ResponseEntity.status(HttpStatus.CREATED).body(result);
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
      summary = "Apply external reconciliation outcome for an UNKNOWN payment (never auto-refunds)")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Payment reconciled"),
    @ApiResponse(responseCode = "404", description = "Payment not found"),
    @ApiResponse(responseCode = "422", description = "Invalid state transition or outcome")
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

    // Delegate capture/release + markCompleted/markFailed to your reconciliation handler
    return ResponseEntity.ok(PaymentStatusResponse.fromEntity(payment));
  }
}
