package paylink.integrations.webhook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import paylink.payments.PaymentLookupPort;
import paylink.payments.entity.PaymentEntity;
import paylink.payments.service.PaymentSettlementService;

class HardCase6DuplicateCallbackTest {

  @Test
  @DisplayName("Hard case 6: TopUpNet sends the same SUCCESS callback twice -> settled once")
  void duplicateCallbackIsIgnored() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    // first INSERT stores the callback (1 row), the second hits the unique key (0 rows)
    when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1, 0);

    PaymentEntity payment =
        new PaymentEntity(
            "PAY-TN-1",
            "idem-tn-1",
            UUID.randomUUID(),
            "TOPUP_NET",
            "01012345678",
            new BigDecimal("100.00"),
            new BigDecimal("1.50"),
            new BigDecimal("101.50"),
            "EGP");
    payment.setWalletCode("WALLET-TN");
    PaymentLookupPort lookup = mock(PaymentLookupPort.class);
    when(lookup.findByPaymentRef("PAY-TN-1")).thenReturn(Optional.of(payment));
    PaymentSettlementService settlement = mock(PaymentSettlementService.class);

    TopUpNetCallbackService service = new TopUpNetCallbackService(jdbc, lookup, settlement);

    assertEquals(
        TopUpNetCallbackService.Result.SETTLED, service.handle("EVT-1", "PAY-TN-1", "SUCCESS"));
    assertEquals(
        TopUpNetCallbackService.Result.DUPLICATE_IGNORED,
        service.handle("EVT-1", "PAY-TN-1", "SUCCESS"));

    verify(settlement, times(1))
        .settlePaymentOutcome(
            anyString(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            anyString(),
            anyBoolean(),
            anyString());
  }
}
