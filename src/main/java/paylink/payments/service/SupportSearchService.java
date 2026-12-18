package paylink.payments.service;

import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import paylink.payments.PaymentLookupPort;
import paylink.payments.PaymentNotFoundException;
import paylink.payments.entity.PaymentEntity;
import paylink.payments.repository.PaymentStateHistoryRepository;
import paylink.refunds.dto.PaymentHistoryEntryDto;
import paylink.refunds.dto.SupportBillerSummaryDto;
import paylink.refunds.dto.SupportCustomerSummaryDto;
import paylink.refunds.dto.SupportLedgerEntryDto;
import paylink.refunds.dto.SupportPaymentDetailsResponse;
import paylink.refunds.dto.SupportRetryAttemptDto;

@Service
public class SupportSearchService {

  private final PaymentLookupPort paymentLookupPort;
  private final PaymentStateHistoryRepository historyRepository;
  private final SupportSearchEnrichmentPort enrichmentPort;

  public SupportSearchService(
      PaymentLookupPort paymentLookupPort,
      PaymentStateHistoryRepository historyRepository,
      SupportSearchEnrichmentPort enrichmentPort) {
    this.paymentLookupPort = Objects.requireNonNull(paymentLookupPort);
    this.historyRepository = Objects.requireNonNull(historyRepository);
    this.enrichmentPort = Objects.requireNonNull(enrichmentPort);
  }

  @Transactional(readOnly = true)
  public SupportPaymentDetailsResponse searchByPaymentRef(String paymentRef) {
    PaymentEntity payment =
        paymentLookupPort
            .findByPaymentRef(paymentRef)
            .orElseThrow(() -> new PaymentNotFoundException(paymentRef));

    List<PaymentHistoryEntryDto> history =
        historyRepository.findByPaymentRefOrderByTransitionedAtAsc(paymentRef).stream()
            .map(PaymentHistoryEntryDto::fromEntity)
            .toList();

    SupportCustomerSummaryDto customer = enrichmentPort.findCustomerByPayment(payment).orElse(null);
    SupportBillerSummaryDto biller =
        enrichmentPort
            .findBillerByCode(payment.getBillerCode(), payment.getCustomerRef())
            .orElse(
                new SupportBillerSummaryDto(
                    payment.getBillerCode(),
                    payment.getBillerCode(),
                    payment.getCustomerRef(),
                    true));
    List<SupportLedgerEntryDto> ledgerEntries =
        enrichmentPort.findLedgerEntriesByPaymentRef(paymentRef);
    List<SupportRetryAttemptDto> retryAttempts =
        enrichmentPort.findRetryAttemptsByPaymentRef(paymentRef);

    return new SupportPaymentDetailsResponse(
        payment.getId(),
        payment.getPaymentRef(),
        payment.getWalletId(),
        payment.getCustomerRef(),
        payment.getBillAmount(),
        payment.getFeeAmount(),
        payment.getTotalAmount(),
        payment.getCurrency(),
        payment.getStatus(),
        payment.getRetryCount(),
        payment.getFailureReason(),
        payment.getCreatedAt(),
        payment.getUpdatedAt(),
        customer,
        biller,
        history,
        ledgerEntries,
        retryAttempts);
  }

  public interface SupportSearchEnrichmentPort {
    java.util.Optional<SupportCustomerSummaryDto> findCustomerByPayment(PaymentEntity payment);

    java.util.Optional<SupportBillerSummaryDto> findBillerByCode(
        String billerCode, String billerAccountRef);

    List<SupportLedgerEntryDto> findLedgerEntriesByPaymentRef(String paymentRef);

    List<SupportRetryAttemptDto> findRetryAttemptsByPaymentRef(String paymentRef);
  }
}
