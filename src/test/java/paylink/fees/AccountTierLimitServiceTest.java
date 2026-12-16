package paylink.fees;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class AccountTierLimitServiceTest {

  private final AccountTierLimitService service = new AccountTierLimitService();

  @Test
  void basicTierAllowsUpTo5000AndRejectsAbove5000() {
    assertEquals(new BigDecimal("5000"), service.getDailyLimit("BASIC"));
    assertDoesNotThrow(
        () -> service.enforceDailyLimit("BASIC", new BigDecimal("3000"), new BigDecimal("2000")));
    assertThrows(
        IllegalArgumentException.class,
        () -> service.enforceDailyLimit("BASIC", new BigDecimal("3000"), new BigDecimal("2001")));
  }

  @Test
  void verifiedTierAllowsUpTo30000AndRejectsAbove30000() {
    assertEquals(new BigDecimal("30000"), service.getDailyLimit("VERIFIED"));
    assertDoesNotThrow(
        () ->
            service.enforceDailyLimit(
                "VERIFIED", new BigDecimal("20000"), new BigDecimal("10000")));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            service.enforceDailyLimit(
                "VERIFIED", new BigDecimal("20000"), new BigDecimal("10001")));
  }
}
