package paylink.refunds.controller;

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
public class RefundController {

  private final RefundService refundService;

  public RefundController(RefundService refundService) {
    this.refundService = refundService;
  }

  @PostMapping("/payments/{paymentRef}/refunds")
  public ResponseEntity<RefundResponse> createRefund(
      @PathVariable String paymentRef, @Valid @RequestBody CreateRefundRequest request) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(refundService.createRefundRequest(paymentRef, request));
  }

  @PostMapping("/refunds/{refundId}/approve")
  public ResponseEntity<RefundResponse> approveRefund(
      @PathVariable UUID refundId, @Valid @RequestBody ReviewRefundRequest request) {
    return ResponseEntity.ok(refundService.approveRefund(refundId, request));
  }

  @PostMapping("/refunds/{refundId}/reject")
  public ResponseEntity<RefundResponse> rejectRefund(
      @PathVariable UUID refundId, @Valid @RequestBody ReviewRefundRequest request) {
    return ResponseEntity.ok(refundService.rejectRefund(refundId, request));
  }
}
