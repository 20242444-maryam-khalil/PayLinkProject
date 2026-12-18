package paylink.payments.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import paylink.payments.service.SupportSearchService;
import paylink.refunds.dto.SupportPaymentDetailsResponse;

@RestController
@RequestMapping("/api/support/payments")
public class SupportPaymentController {

  private final SupportSearchService supportSearchService;

  public SupportPaymentController(SupportSearchService supportSearchService) {
    this.supportSearchService = supportSearchService;
  }

  @GetMapping("/{paymentRef}")
  public ResponseEntity<SupportPaymentDetailsResponse> getPaymentDetails(
      @PathVariable String paymentRef) {
    return ResponseEntity.ok(supportSearchService.searchByPaymentRef(paymentRef));
  }
}
