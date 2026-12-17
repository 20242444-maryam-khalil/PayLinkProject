package paylink.payments.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import paylink.payments.PaymentNotFoundException;
import paylink.payments.service.SupportSearchService;
import paylink.refunds.dto.SupportPaymentDetailsResponse;

@RestController
@RequestMapping("/api/support/payments")
@Tag(name = "Support Payment Search", description = "Support endpoints for inspecting payments and transition history")
public class SupportPaymentController {

    private final SupportSearchService supportSearchService;

    public SupportPaymentController(SupportSearchService supportSearchService) {
        this.supportSearchService = supportSearchService;
    }

    @GetMapping("/{paymentRef}")
    @Operation(summary = "Get payment details and state history by reference (FR-20)")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Payment found with ordered state history"),
        @ApiResponse(responseCode = "404", description = "Payment reference not found")
    })
    public ResponseEntity<SupportPaymentDetailsResponse> getPaymentByRef(@PathVariable String paymentRef) {
        SupportPaymentDetailsResponse details = supportSearchService.searchByPaymentRef(paymentRef);
        return ResponseEntity.ok(details);
    }

    @ExceptionHandler(PaymentNotFoundException.class)
    public ResponseEntity<NotFoundError> onPaymentNotFound(PaymentNotFoundException ex) {
        NotFoundError payload = new NotFoundError("PAYMENT_NOT_FOUND", ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(payload);
    }

    public record NotFoundError(String error, String message) {
    }
}