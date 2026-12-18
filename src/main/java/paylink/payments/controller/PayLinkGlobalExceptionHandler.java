package paylink.payments.controller;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.NoSuchElementException;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import paylink.payments.PaymentNotFoundException;
import paylink.payments.idempotency.IdempotencyConflictException;
import paylink.payments.state.InvalidPaymentStateTransitionException;

@RestControllerAdvice
public class PayLinkGlobalExceptionHandler {

  public record ApiErrorResponse(
      @Schema(example = "409") int status,
      @Schema(example = "IDEMPOTENCY_CONFLICT") String code,
      @Schema(example = "Idempotency key already used with a different request payload")
          String message,
      Instant timestamp) {}

  @ExceptionHandler({
    IdempotencyConflictException.class,
    jakarta.persistence.OptimisticLockException.class,
    PessimisticLockingFailureException.class,
    CannotAcquireLockException.class
  })
  public ResponseEntity<ApiErrorResponse> handleConflict(Exception ex) {
    String code =
        ex instanceof IdempotencyConflictException
            ? "IDEMPOTENCY_CONFLICT"
            : "CONCURRENT_MODIFICATION_CONFLICT";
    String message =
        ex.getMessage() != null && !ex.getMessage().isBlank()
            ? ex.getMessage()
            : "Concurrent update or lock conflict on resource";
    return ResponseEntity.status(HttpStatus.CONFLICT)
        .body(new ApiErrorResponse(HttpStatus.CONFLICT.value(), code, message, Instant.now()));
  }

  @ExceptionHandler({PaymentNotFoundException.class, NoSuchElementException.class})
  public ResponseEntity<ApiErrorResponse> handleNotFound(RuntimeException ex) {
    return ResponseEntity.status(HttpStatus.NOT_FOUND)
        .body(
            new ApiErrorResponse(
                HttpStatus.NOT_FOUND.value(), "NOT_FOUND", ex.getMessage(), Instant.now()));
  }

  @ExceptionHandler(InvalidPaymentStateTransitionException.class)
  public ResponseEntity<ApiErrorResponse> handleInvalidTransition(
      InvalidPaymentStateTransitionException ex) {
    return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
        .body(
            new ApiErrorResponse(
                HttpStatus.UNPROCESSABLE_ENTITY.value(),
                "INVALID_STATE_TRANSITION",
                ex.getMessage(),
                Instant.now()));
  }

  @ExceptionHandler(IllegalStateException.class)
  public ResponseEntity<ApiErrorResponse> handleIllegalState(IllegalStateException ex) {
    String msg = ex.getMessage() != null ? ex.getMessage() : "Invalid state";
    String lower = msg.toLowerCase();
    if (lower.contains("already exists") || lower.contains("pending refund")) {
      return ResponseEntity.status(HttpStatus.CONFLICT)
          .body(
              new ApiErrorResponse(
                  HttpStatus.CONFLICT.value(), "DUPLICATE_PENDING_REFUND", msg, Instant.now()));
    }
    return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
        .body(
            new ApiErrorResponse(
                HttpStatus.UNPROCESSABLE_ENTITY.value(),
                "INVALID_OPERATION_STATE",
                msg,
                Instant.now()));
  }

  @ExceptionHandler(IllegalArgumentException.class)
  public ResponseEntity<ApiErrorResponse> handleIllegalArgument(IllegalArgumentException ex) {
    String msg = ex.getMessage() != null ? ex.getMessage() : "Invalid argument";
    if (msg.toLowerCase().contains("not found")) {
      return ResponseEntity.status(HttpStatus.NOT_FOUND)
          .body(
              new ApiErrorResponse(HttpStatus.NOT_FOUND.value(), "NOT_FOUND", msg, Instant.now()));
    }
    return ResponseEntity.status(HttpStatus.BAD_REQUEST)
        .body(
            new ApiErrorResponse(
                HttpStatus.BAD_REQUEST.value(), "BAD_REQUEST", msg, Instant.now()));
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  public ResponseEntity<ProblemDetail> handleValidation(MethodArgumentNotValidException ex) {
    ProblemDetail pd = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
    pd.setTitle("Validation Failed");
    pd.setDetail(
        ex.getBindingResult().getFieldErrors().stream()
            .map(err -> err.getField() + ": " + err.getDefaultMessage())
            .reduce((a, b) -> a + "; " + b)
            .orElse("Request validation failed"));
    return ResponseEntity.badRequest().body(pd);
  }
}
