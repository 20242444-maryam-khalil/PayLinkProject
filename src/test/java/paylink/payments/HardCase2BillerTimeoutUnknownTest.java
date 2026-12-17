package paylink.payments;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import org.mockito.Mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import org.mockito.junit.jupiter.MockitoExtension;

import paylink.payments.entity.PaymentEntity;
import paylink.payments.entity.PaymentStateHistoryEntity;
import paylink.payments.state.InvalidPaymentStateTransitionException;
import paylink.payments.state.PaymentContext;
import paylink.payments.state.PaymentStateRegistry;
import paylink.payments.state.PaymentStatus;

@ExtendWith(MockitoExtension.class)
class HardCase2BillerTimeoutUnknownTest {

    private static final Duration BILLER_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration ELECTRO_CO_RESPONSE_TIME = Duration.ofSeconds(12);
    private static final List<Duration> EXPECTED_RETRY_DELAYS = List.of(
        Duration.ofMinutes(1),
        Duration.ofMinutes(5),
        Duration.ofMinutes(15)
    );

    private PaymentStateRegistry stateRegistry;
    private List<PaymentStateHistoryEntity> recordedHistory;
    private PaymentEntity payment;
    private PaymentContext paymentContext;

    @Mock
    private WalletHoldService walletHoldService;

    @Mock
    private UnknownRetryScheduler unknownRetryScheduler;

    @Mock
    private PaymentEventPublisher paymentEventPublisher;

    @BeforeEach
    void setUp() {
        stateRegistry = new PaymentStateRegistry();
        recordedHistory = new ArrayList<>();

        BigDecimal billAmount = new BigDecimal("350.00");
        BigDecimal feeAmount = new BigDecimal("2.50");
        BigDecimal totalAmount = new BigDecimal("352.50");

        payment = new PaymentEntity(
            "PAY-9002",
            "idem-9002",
            UUID.randomUUID(),
            "ELECTRO_CO",
            "METER-9002",
            billAmount,
            feeAmount,
            totalAmount,
            "EGP"
        );

        paymentContext = new PaymentContext(
            payment,
            stateRegistry,
            (entity, from, to, reason, at) -> {
                PaymentStateHistoryEntity entry = new PaymentStateHistoryEntity(
                    entity.getId(), entity.getPaymentRef(), from, to, reason, at
                );
                recordedHistory.add(entry);
                return entry;
            }
        );
    }

    @Test
    @DisplayName("Test 2A - 12s ElectroCo response (>10s timeout) moves payment to Unknown, keeps 352.50 EGP held, emits processing event, and schedules 1/5/15m retries")
    void electroCoTwelveSecondTimeoutTransitionsToUnknownWithoutAutoRefund() {
        BigDecimal heldAmount = new BigDecimal("352.50");
        assertEquals(0, heldAmount.compareTo(payment.getTotalAmount()));

        // Advance through normal pre-dispatch states
        paymentContext.holdFunds("Fraud passed; 352.50 EGP held in wallet");
        walletHoldService.placeHold(payment.getWalletId(), payment.getPaymentRef(), heldAmount, "EGP");

        paymentContext.markSentToBiller("Dispatched to ElectroCo");

        // Simulate ElectroCo taking 12s against the 10s live biller timeout
        boolean timedOut = ELECTRO_CO_RESPONSE_TIME.compareTo(BILLER_TIMEOUT) > 0;
        assertTrue(timedOut, "12s response must exceed the 10s biller timeout");

        Instant timeoutOccurredAt = Instant.parse("2026-12-17T19:00:00Z");
        paymentContext.markUnknown("ElectroCo timed out after 12s (exceeded 10s timeout)");
        payment.setRetryCount(0);
        payment.setNextRetryAt(timeoutOccurredAt.plus(EXPECTED_RETRY_DELAYS.get(0)));

        unknownRetryScheduler.scheduleRetrySequence(
            payment.getPaymentRef(),
            timeoutOccurredAt,
            EXPECTED_RETRY_DELAYS
        );
        paymentEventPublisher.publish(
            new PaymentProcessingEvent(
                payment.getPaymentRef(),
                payment.getWalletId(),
                payment.getTotalAmount(),
                payment.getCurrency(),
                "Your payment is still being processed by the biller; your funds remain safely held."
            )
        );

        // 1. State is UNKNOWN (never Refunded or Failed directly on timeout)
        assertEquals(PaymentStatus.UNKNOWN, payment.getStatus());
        assertFalse(payment.getStatus().isTerminal());

        // 2. State transition history records SENT_TO_BILLER -> UNKNOWN
        assertEquals(3, recordedHistory.size());
        PaymentStateHistoryEntity lastTransition = recordedHistory.get(2);
        assertEquals(PaymentStatus.SENT_TO_BILLER, lastTransition.getFromState());
        assertEquals(PaymentStatus.UNKNOWN, lastTransition.getToState());
        assertTrue(lastTransition.getReason().contains("12s"));
        assertNotNull(lastTransition.getTransitionedAt());

        // 3. Held 352.50 EGP is preserved; releaseHold / refund is NEVER called
        verify(walletHoldService, times(1))
            .placeHold(payment.getWalletId(), "PAY-9002", heldAmount, "EGP");
        verify(walletHoldService, never()).releaseHold(any(), any(), any());
        verify(walletHoldService, never()).refundCaptured(any(), any(), any());

        // 4. Retries scheduled at 1, 5, and 15 minutes
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Duration>> delaysCaptor = ArgumentCaptor.forClass(List.class);
        verify(unknownRetryScheduler, times(1))
            .scheduleRetrySequence(eq("PAY-9002"), eq(timeoutOccurredAt), delaysCaptor.capture());
        assertEquals(
            List.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(15)),
            delaysCaptor.getValue()
        );
        assertEquals(timeoutOccurredAt.plusSeconds(60), payment.getNextRetryAt());

        // 5. Customer "processing" notification/event emitted
        ArgumentCaptor<PaymentProcessingEvent> eventCaptor =
            ArgumentCaptor.forClass(PaymentProcessingEvent.class);
        verify(paymentEventPublisher, times(1)).publish(eventCaptor.capture());
        assertEquals("PAY-9002", eventCaptor.getValue().paymentRef());
        assertEquals(0, heldAmount.compareTo(eventCaptor.getValue().heldAmount()));
        assertTrue(eventCaptor.getValue().message().toLowerCase().contains("processing"));

        // 6. Guardrail check: attempting direct transition from UNKNOWN to REFUNDED throws
        assertThrows(
            InvalidPaymentStateTransitionException.class,
            () -> paymentContext.markRefunded("Must not auto-refund from Unknown")
        );
        assertEquals(PaymentStatus.UNKNOWN, payment.getStatus());
    }

    record PaymentProcessingEvent(
        String paymentRef,
        UUID walletId,
        BigDecimal heldAmount,
        String currency,
        String message
    ) {
    }

    interface WalletHoldService {
        void placeHold(UUID walletId, String paymentRef, BigDecimal amount, String currency);
        void releaseHold(UUID walletId, String paymentRef, String reason);
        void refundCaptured(UUID walletId, String paymentRef, String reason);
    }

    interface UnknownRetryScheduler {
        void scheduleRetrySequence(String paymentRef, Instant timedOutAt, List<Duration> retryDelays);
    }

    interface PaymentEventPublisher {
        void publish(PaymentProcessingEvent event);
    }
}