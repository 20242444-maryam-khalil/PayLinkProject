package paylink.payments.idempotency;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import paylink.payments.state.PaymentStatus;

class IdempotencyServiceValidationTest {

  private IdempotencyRecordRepository repository;
  private IdempotencyService service;

  @BeforeEach
  void setUp() {
    repository = mock(IdempotencyRecordRepository.class);
    service = new IdempotencyService(repository);
  }

  @Test
  void findExistingRejectsBlankIdempotencyKey() {
    org.mockito.Mockito.when(repository.findByIdempotencyKey("   ")).thenReturn(Optional.empty());
    assertThrows(
        IllegalArgumentException.class, () -> service.findExisting("   ", "hash-123"));
  }

  @Test
  void findExistingRejectsBlankRequestHash() {
    org.mockito.Mockito.when(repository.findByIdempotencyKey("key-1")).thenReturn(Optional.empty());
    assertThrows(IllegalArgumentException.class, () -> service.findExisting("key-1", "  "));
  }

  @Test
  void storeRejectsBlankIdempotencyKeyOrRequestHash() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            service.store(
                "", "hash-123", "PAY-1", PaymentStatus.COMPLETED, "{\"ok\":true}"));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            service.store(
                "key-1", "", "PAY-1", PaymentStatus.COMPLETED, "{\"ok\":true}"));
  }
}
