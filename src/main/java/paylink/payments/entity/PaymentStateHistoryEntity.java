package paylink.payments.entity;

import jakarta.persistence.*;
import paylink.payments.state.PaymentStatus;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payment_state_history", indexes = {
    @Index(name = "idx_psh_payment_id", columnList = "payment_id, transitioned_at")
})
public class PaymentStateHistoryEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "payment_id", nullable = false, updatable = false)
    private UUID paymentId;

    @Column(name = "payment_ref", nullable = false, updatable = false, length = 64)
    private String paymentRef;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_state", nullable = false, updatable = false, length = 32)
    private PaymentStatus fromState;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_state", nullable = false, updatable = false, length = 32)
    private PaymentStatus toState;

    @Column(name = "reason", nullable = false, updatable = false, length = 500)
    private String reason;

    @Column(name = "transitioned_at", nullable = false, updatable = false)
    private Instant transitionedAt;

    protected PaymentStateHistoryEntity() {
    }

    public PaymentStateHistoryEntity(UUID paymentId,
                                     String paymentRef,
                                     PaymentStatus fromState,
                                     PaymentStatus toState,
                                     String reason,
                                     Instant transitionedAt) {
        this.paymentId = paymentId;
        this.paymentRef = paymentRef;
        this.fromState = fromState;
        this.toState = toState;
        this.reason = reason;
        this.transitionedAt = transitionedAt;
    }

    public UUID getId() { return id; }
    public UUID getPaymentId() { return paymentId; }
    public String getPaymentRef() { return paymentRef; }
    public PaymentStatus getFromState() { return fromState; }
    public PaymentStatus getToState() { return toState; }
    public String getReason() { return reason; }
    public Instant getTransitionedAt() { return transitionedAt; }
}