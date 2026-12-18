package paylink.integrations.webhook;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Webhook called by TopUpNet minutes after it accepted a payment. */
@RestController
@RequestMapping("/api/webhooks/topupnet")
public class TopUpNetCallbackController {

  public record CallbackRequest(
      String eventId, @NotBlank String paymentRef, @NotBlank String status) {}

  private final TopUpNetCallbackService callbackService;

  public TopUpNetCallbackController(TopUpNetCallbackService callbackService) {
    this.callbackService = callbackService;
  }

  @PostMapping("/callback")
  public ResponseEntity<String> handleCallback(@Valid @RequestBody CallbackRequest req) {
    TopUpNetCallbackService.Result result =
        callbackService.handle(req.eventId(), req.paymentRef(), req.status());
    return ResponseEntity.ok(
        result == TopUpNetCallbackService.Result.DUPLICATE_IGNORED
            ? "DUPLICATE_IGNORED"
            : "ACCEPTED");
  }
}
