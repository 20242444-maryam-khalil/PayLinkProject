package paylink.payments.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import paylink.payments.service.SupportSearchService;
import paylink.refunds.dto.SupportPaymentDetailsResponse;

@RestController
@RequestMapping("/api/support/payments")
@Tag(
    name = "Support Search",
    description =
        "Full payment details for support: state history, customer, biller, ledger, retries")
public class SupportPaymentController {

  private final SupportSearchService supportSearchService;

  public SupportPaymentController(SupportSearchService supportSearchService) {
    this.supportSearchService = supportSearchService;
  }

  @GetMapping("/{paymentRef}")
  @Operation(
      summary =
          "Search a payment by reference with its full transition history, wallet ledger entries and"
              + " retry attempts (FR-20)")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Payment details returned"),
    @ApiResponse(responseCode = "404", description = "Payment not found")
  })
  public ResponseEntity<SupportPaymentDetailsResponse> getPaymentDetails(
      @PathVariable String paymentRef) {
    return ResponseEntity.ok(supportSearchService.searchByPaymentRef(paymentRef));
  }
}
