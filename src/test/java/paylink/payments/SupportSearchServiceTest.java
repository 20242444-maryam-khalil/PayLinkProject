package paylink.payments;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import paylink.payments.entity.PaymentEntity;
import paylink.payments.entity.PaymentStateHistoryEntity;
import paylink.payments.repository.PaymentStateHistoryRepository;
import paylink.payments.service.SupportSearchService;
import paylink.payments.service.SupportSearchService.SupportSearchEnrichmentPort;
import paylink.payments.state.PaymentStatus;
import paylink.refunds.dto.SupportBillerSummaryDto;
import paylink.refunds.dto.SupportCustomerSummaryDto;
import paylink.refunds.dto.SupportLedgerEntryDto;
import paylink.refunds.dto.SupportPaymentDetailsResponse;
import paylink.refunds.dto.SupportRetryAttemptDto;

/**
 * FR-20: support can search a payment by reference and sees the full transition history, who paid,
 * the biller, the wallet ledger entries and the Unknown re-query attempts.
 */
@ExtendWith(MockitoExtension.class)
class SupportSearchServiceTest {

  @Mock private PaymentLookupPort paymentLookupPort;
  @Mock private PaymentStateHistoryRepository historyRepository;
  @Mock private SupportSearchEnrichmentPort enrichmentPort;

  private SupportSearchService supportSearchService;
  private PaymentEntity payment;

  @BeforeEach
  void setUp() {
    supportSearchService =
        new SupportSearchService(paymentLookupPort, historyRepository, enrichmentPort);

    payment =
        new PaymentEntity(
            "PAY-S1",
            "idem-s1",
            UUID.randomUUID(),
            "ELECTRO_CO",
            "METER-1",
            new BigDecimal("350.00"),
            new BigDecimal("2.50"),
            new BigDecimal("352.50"),
            "EGP");
    payment.setStatus(PaymentStatus.COMPLETED);
    payment.setWalletCode("WALLET-S1");
    payment.setRetryCount(1);

    lenient().when(paymentLookupPort.findByPaymentRef("PAY-S1")).thenReturn(Optional.of(payment));
    lenient()
        .when(historyRepository.findByPaymentRefOrderByTransitionedAtAsc("PAY-S1"))
        .thenReturn(
            List.of(
                new PaymentStateHistoryEntity(
                    payment.getId(),
                    "PAY-S1",
                    PaymentStatus.INITIATED,
                    PaymentStatus.FUNDS_HELD,
                    "fraud passed",
                    Instant.now()),
                new PaymentStateHistoryEntity(
                    payment.getId(),
                    "PAY-S1",
                    PaymentStatus.FUNDS_HELD,
                    PaymentStatus.SENT_TO_BILLER,
                    "dispatched",
                    Instant.now())));
  }

  @Test
  @DisplayName(
      "Search returns the payment with history, customer, biller fallback, ledger and retries")
  void searchByPaymentRefReturnsFullDetails() {
    when(enrichmentPort.findCustomerByPayment(payment))
        .thenReturn(
            Optional.of(
                new SupportCustomerSummaryDto(
                    7L,
                    "ext-7",
                    "Sara Mahmoud",
                    "sara@example.com",
                    9L,
                    "ACC-9",
                    "CONSUMER",
                    "ACTIVE")));
    when(enrichmentPort.findBillerByCode("ELECTRO_CO", "METER-1")).thenReturn(Optional.empty());
    when(enrichmentPort.findLedgerEntriesByPaymentRef("PAY-S1"))
        .thenReturn(
            List.of(
                new SupportLedgerEntryDto(
                    "PAY-S1-H",
                    "BILL_PAYMENT",
                    "PENDING",
                    "DEBIT",
                    "WALLET-S1",
                    new BigDecimal("352.50"),
                    BigDecimal.ZERO,
                    new BigDecimal("647.50"),
                    "EGP",
                    "Wallet hold",
                    Instant.now())));
    when(enrichmentPort.findRetryAttemptsByPaymentRef("PAY-S1"))
        .thenReturn(
            List.of(
                new SupportRetryAttemptDto(
                    1, "EXECUTED", Instant.now(), Instant.now(), "QUERY", "n/a")));

    SupportPaymentDetailsResponse response = supportSearchService.searchByPaymentRef("PAY-S1");

    assertEquals("PAY-S1", response.paymentRef());
    assertEquals(PaymentStatus.COMPLETED, response.status());
    assertEquals(2, response.history().size());
    assertEquals("Sara Mahmoud", response.customer().fullName());

    // Biller fallback when no biller catalog row exists: built from the payment itself
    SupportBillerSummaryDto biller = response.biller();
    assertEquals("ELECTRO_CO", biller.billerCode());
    assertEquals("METER-1", biller.billerAccountRef());
    assertTrue(biller.active());

    assertEquals(1, response.ledgerEntries().size());
    assertEquals("PAY-S1-H", response.ledgerEntries().get(0).transactionRef());
    assertEquals(1, response.retryAttempts().size());
    assertNotNull(response.customer().email());
  }

  @Test
  @DisplayName("The response survives a missing customer (wallet/account not resolvable)")
  void missingCustomerIsTolerated() {
    when(enrichmentPort.findCustomerByPayment(payment)).thenReturn(Optional.empty());
    when(enrichmentPort.findBillerByCode("ELECTRO_CO", "METER-1")).thenReturn(Optional.empty());
    when(enrichmentPort.findLedgerEntriesByPaymentRef("PAY-S1")).thenReturn(List.of());
    when(enrichmentPort.findRetryAttemptsByPaymentRef("PAY-S1")).thenReturn(List.of());

    SupportPaymentDetailsResponse response = supportSearchService.searchByPaymentRef("PAY-S1");

    assertNull(response.customer());
    assertEquals(PaymentStatus.COMPLETED, response.status());
    assertEquals(2, response.history().size());
  }
}
