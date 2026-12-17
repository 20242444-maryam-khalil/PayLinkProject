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
import paylink.refunds.dto.SupportPaymentDetailsResponse;

@Service
public class SupportSearchService {

    private final PaymentLookupPort paymentLookupPort;
    private final PaymentStateHistoryRepository historyRepository;

    public SupportSearchService(PaymentLookupPort paymentLookupPort,
                                PaymentStateHistoryRepository historyRepository) {
        this.paymentLookupPort = Objects.requireNonNull(paymentLookupPort, "paymentLookupPort must not be null");
        this.historyRepository = Objects.requireNonNull(historyRepository, "historyRepository must not be null");
    }

    @Transactional(readOnly = true)
    public SupportPaymentDetailsResponse searchByPaymentRef(String paymentRef) {
        Objects.requireNonNull(paymentRef, "paymentRef must not be null");

        PaymentEntity payment = paymentLookupPort.findByPaymentRef(paymentRef)
            .orElseThrow(() -> new PaymentNotFoundException(paymentRef));

        List<PaymentHistoryEntryDto> history = historyRepository
            .findByPaymentRefOrderByTransitionedAtAsc(paymentRef)
            .stream()
            .map(PaymentHistoryEntryDto::fromEntity)
            .toList();

        return SupportPaymentDetailsResponse.from(payment, history);
    }
}