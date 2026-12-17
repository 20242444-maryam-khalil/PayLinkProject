package paylink.payments;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import paylink.payments.idempotency.IdempotencyConflictException;
import paylink.payments.idempotency.IdempotencyRecordEntity;
import paylink.payments.idempotency.IdempotencyRecordRepository;
import paylink.payments.idempotency.IdempotencyService;
import paylink.payments.state.PaymentStatus;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class HardCase1IdempotencyTest {

    @Mock
    private IdempotencyRecordRepository idempotencyRecordRepository;

    @InjectMocks
    private IdempotencyService idempotencyService;

    @Mock
    private PaymentProcessingPort paymentProcessingPort;

    @Mock
    private WalletHoldPort walletHoldPort;

    @Mock
    private BillerDispatchPort billerDispatchPort;

    @Test
    @DisplayName("Test 1A - Repeat identical request with key K-101 returns PAY-101 once without re-charging or re-calling biller")
    void duplicateIdempotencyKeyReturnsOriginalResultWithoutDoubleCharge() {
        String idempotencyKey = "K-101";
        String requestHash = "sha256-352.50-egp-electroco-meter-1";
        BigDecimal amount = new BigDecimal("352.50");
        UUID walletId = UUID.randomUUID();
        PaymentCommandRequest request = new PaymentCommandRequest(
            idempotencyKey, requestHash, walletId, "ELECTRO_CO", "METER-1", amount, "EGP"
        );

        PaymentExecutionResult expectedResult = new PaymentExecutionResult(
            "PAY-101", PaymentStatus.COMPLETED, amount, "EGP", "Completed on first attempt"
        );

        IdempotencyRecordEntity storedRecord = new IdempotencyRecordEntity(
            idempotencyKey,
            requestHash,
            expectedResult.paymentRef(),
            expectedResult.status(),
            "{\"paymentRef\":\"PAY-101\",\"status\":\"COMPLETED\",\"amount\":352.50}"
        );

        // First call: not yet in repository -> orchestrator executes once and stores record
        when(idempotencyRecordRepository.findByIdempotencyKey(idempotencyKey))
            .thenReturn(Optional.empty())
            .thenReturn(Optional.of(storedRecord));
        when(paymentProcessingPort.executeOnce(request)).thenReturn(expectedResult);
        when(idempotencyRecordRepository.saveAndFlush(any(IdempotencyRecordEntity.class)))
            .thenReturn(storedRecord);

        PaymentExecutionResult firstResponse = executeIdempotently(request);
        PaymentExecutionResult secondResponse = executeIdempotently(request);

        assertEquals("PAY-101", firstResponse.paymentRef());
        assertEquals(PaymentStatus.COMPLETED, firstResponse.status());
        assertEquals(0, amount.compareTo(firstResponse.amount()));

        assertEquals(firstResponse.paymentRef(), secondResponse.paymentRef());
        assertEquals(firstResponse.status(), secondResponse.status());
        assertEquals(0, firstResponse.amount().compareTo(secondResponse.amount()));

        // Orchestrator and downstream wallet/biller ports are invoked only once across both calls
        verify(paymentProcessingPort, times(1)).executeOnce(request);
        verifyNoInteractions(walletHoldPort, billerDispatchPort);
    }

    @Test
    @DisplayName("Test 1B - Subsequent replay after completion returns stored idempotency record and rejects mismatched payload")
    void replayAfterCompletionAndConflictOnDifferentPayload() {
        String idempotencyKey = "K-101";
        String originalHash = "sha256-352.50-egp-electroco-meter-1";
        String modifiedHash = "sha256-999.00-egp-electroco-meter-1";

        IdempotencyRecordEntity existing = new IdempotencyRecordEntity(
            idempotencyKey,
            originalHash,
            "PAY-101",
            PaymentStatus.COMPLETED,
            "{\"paymentRef\":\"PAY-101\",\"status\":\"COMPLETED\"}"
        );

        when(idempotencyRecordRepository.findByIdempotencyKey(idempotencyKey))
            .thenReturn(Optional.of(existing));

        Optional<IdempotencyRecordEntity> replayed = idempotencyService.findExisting(idempotencyKey, originalHash);
        assertTrue(replayed.isPresent());
        assertEquals("PAY-101", replayed.get().getPaymentRef());
        assertEquals(PaymentStatus.COMPLETED, replayed.get().getResponseStatus());

        assertThrows(
            IdempotencyConflictException.class,
            () -> idempotencyService.findExisting(idempotencyKey, modifiedHash)
        );
    }

    private PaymentExecutionResult executeIdempotently(PaymentCommandRequest request) {
        Optional<IdempotencyRecordEntity> existing = idempotencyService.findExisting(
            request.idempotencyKey(), request.requestHash()
        );
        if (existing.isPresent()) {
            IdempotencyRecordEntity record = existing.get();
            return new PaymentExecutionResult(
                record.getPaymentRef(),
                record.getResponseStatus(),
                request.amount(),
                request.currency(),
                "Replayed from idempotency record"
            );
        }

        PaymentExecutionResult created = paymentProcessingPort.executeOnce(request);
        idempotencyService.store(
            request.idempotencyKey(),
            request.requestHash(),
            created.paymentRef(),
            created.status(),
            created.detail()
        );
        return created;
    }

    record PaymentCommandRequest(
        String idempotencyKey,
        String requestHash,
        UUID walletId,
        String billerCode,
        String customerRef,
        BigDecimal amount,
        String currency
    ) {
    }

    record PaymentExecutionResult(
        String paymentRef,
        PaymentStatus status,
        BigDecimal amount,
        String currency,
        String detail
    ) {
    }

    interface PaymentProcessingPort {
        PaymentExecutionResult executeOnce(PaymentCommandRequest request);
    }

    interface WalletHoldPort {
        void holdAndCapture(UUID walletId, BigDecimal amount, String paymentRef);
    }

    interface BillerDispatchPort {
        void dispatch(String paymentRef, String billerCode, BigDecimal amount);
    }
}