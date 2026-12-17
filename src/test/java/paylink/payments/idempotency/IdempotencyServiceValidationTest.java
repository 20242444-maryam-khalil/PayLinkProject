package paylink.payments.idempotency;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import paylink.payments.state.PaymentStatus;

class IdempotencyServiceValidationTest {

  private IdempotencyService service;

  @BeforeEach
  void setUp() {
    service = new IdempotencyService(mock(IdempotencyRecordRepository.class));
  }

  @Test
  void findExistingRejectsBlankIdempotencyKey() {
    assertThrows(IllegalArgumentException.class, () -> service.findExisting("   ", "hash-123"));
  }

  @Test
  void findExistingRejectsBlankRequestHash() {
    assertThrows(IllegalArgumentException.class, () -> service.findExisting("key-1", "  "));
  }

  @Test
  void storeRejectsBlankIdempotencyKeyOrRequestHash() {
    assertThrows(
        IllegalArgumentException.class,
        () -> service.store("", "hash-123", "PAY-1", PaymentStatus.COMPLETED, "{\"ok\":true}"));
    assertThrows(
        IllegalArgumentException.class,
        () -> service.store("key-1", "", "PAY-1", PaymentStatus.COMPLETED, "{\"ok\":true}"));
  }
}
