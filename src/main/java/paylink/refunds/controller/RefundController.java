package paylink.refunds.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import paylink.refunds.dto.CreateRefundRequest;
import paylink.refunds.dto.RefundResponse;
import paylink.refunds.dto.ReviewRefundRequest;
import paylink.refunds.service.RefundService;

@RestController
@RequestMapping("/api")
@Tag(
    name = "Refunds",
    description = "Customer refund requests on completed payments and support approval workflow")
public class RefundController {

  private final RefundService refundService;

  public RefundController(RefundService refundService) {
    this.refundService = refundService;
  }

  @PostMapping("/payments/{paymentRef}/refunds")
  @Operation(
      summary = "Request a refund for a COMPLETED payment (FR-27); creates a PENDING request")
  @ApiResponses({
    @ApiResponse(responseCode = "201", description = "Refund request created"),
    @ApiResponse(
        responseCode = "422",
        description = "Payment not COMPLETED or request not pending"),
    @ApiResponse(responseCode = "404", description = "Payment not found")
  })
  public ResponseEntity<RefundResponse> createRefund(
      @PathVariable String paymentRef, @Valid @RequestBody CreateRefundRequest request) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(refundService.createRefundRequest(paymentRef, request));
  }

  @PostMapping("/refunds/{refundId}/approve")
  @Operation(
      summary =
          "Approve a pending refund request; payment moves COMPLETED -> REFUNDED and the wallet is"
              + " credited")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Refund approved and wallet credited"),
    @ApiResponse(responseCode = "404", description = "Refund or reviewer not found"),
    @ApiResponse(responseCode = "422", description = "Refund not pending or payment not COMPLETED")
  })
  public ResponseEntity<RefundResponse> approveRefund(
      @PathVariable UUID refundId, @Valid @RequestBody ReviewRefundRequest request) {
    return ResponseEntity.ok(refundService.approveRefund(refundId, request));
  }

  @PostMapping("/refunds/{refundId}/reject")
  @Operation(summary = "Reject a pending refund request; a review note is required")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Refund rejected"),
    @ApiResponse(responseCode = "400", description = "Review note missing"),
    @ApiResponse(responseCode = "404", description = "Refund or reviewer not found")
  })
  public ResponseEntity<RefundResponse> rejectRefund(
      @PathVariable UUID refundId, @Valid @RequestBody ReviewRefundRequest request) {
    return ResponseEntity.ok(refundService.rejectRefund(refundId, request));
  }
}
