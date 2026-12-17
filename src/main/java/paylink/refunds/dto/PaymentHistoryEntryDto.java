package paylink.refunds.dto;

import java.time.Instant;
import java.util.UUID;

import paylink.payments.entity.PaymentStateHistoryEntity;
import paylink.payments.state.PaymentStatus;

public record PaymentHistoryEntryDto(
    UUID id,
    PaymentStatus fromState,
    PaymentStatus toState,
    String reason,
    Instant transitionedAt
) {
    public static PaymentHistoryEntryDto fromEntity(PaymentStateHistoryEntity entity) {
        return new PaymentHistoryEntryDto(
            entity.getId(),
            entity.getFromState(),
            entity.getToState(),
            entity.getReason(),
            entity.getTransitionedAt()
        );
    }
}