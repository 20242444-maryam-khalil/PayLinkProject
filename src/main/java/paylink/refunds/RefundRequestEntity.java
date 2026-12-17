package paylink.refunds;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "refund_requests", indexes = {
    @Index(name = "idx_refund_requests_payment_ref", columnList = "payment_ref"),
    @Index(name = "idx_refund_requests_payment_status", columnList = "payment_ref, status")
})
public class RefundRequestEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "payment_id", nullable = false, updatable = false)
    private UUID paymentId;

    @Column(name = "payment_ref", nullable = false, updatable = false, length = 64)
    private String paymentRef;

    @Column(name = "wallet_id", nullable = false, updatable = false)
    private UUID walletId;

    @Column(name = "refund_amount", nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal refundAmount;

    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "requested_by", nullable = false, updatable = false, length = 128)
    private String requestedBy;

    @Column(name = "reason", nullable = false, updatable = false, length = 500)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private RefundStatus status = RefundStatus.PENDING;

    @Column(name = "reviewed_by", length = 128)
    private String reviewedBy;

    @Column(name = "review_note", length = 500)
    private String reviewNote;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    protected RefundRequestEntity() {
    }

    public RefundRequestEntity(UUID paymentId,
                               String paymentRef,
                               UUID walletId,
                               BigDecimal refundAmount,
                               String currency,
                               String requestedBy,
                               String reason) {
        this.paymentId = Objects.requireNonNull(paymentId, "paymentId must not be null");
        this.paymentRef = Objects.requireNonNull(paymentRef, "paymentRef must not be null");
        this.walletId = Objects.requireNonNull(walletId, "walletId must not be null");
        this.refundAmount = Objects.requireNonNull(refundAmount, "refundAmount must not be null");
        this.currency = Objects.requireNonNull(currency, "currency must not be null");
        this.requestedBy = Objects.requireNonNull(requestedBy, "requestedBy must not be null");
        this.reason = Objects.requireNonNull(reason, "reason must not be null");
        this.status = RefundStatus.PENDING;
        this.createdAt = Instant.now();
    }

    public void approve(String reviewerId, String note, Instant decidedAt) {
        ensurePending("approve");
        this.status = RefundStatus.APPROVED;
        this.reviewedBy = Objects.requireNonNull(reviewerId, "reviewerId must not be null");
        this.reviewNote = note;
        this.reviewedAt = Objects.requireNonNull(decidedAt, "decidedAt must not be null");
    }

    public void reject(String reviewerId, String note, Instant decidedAt) {
        ensurePending("reject");
        this.status = RefundStatus.REJECTED;
        this.reviewedBy = Objects.requireNonNull(reviewerId, "reviewerId must not be null");
        this.reviewNote = Objects.requireNonNull(note, "reviewNote must not be null");
        this.reviewedAt = Objects.requireNonNull(decidedAt, "decidedAt must not be null");
    }

    private void ensurePending(String action) {
        if (!this.status.isPending()) {
            throw new IllegalStateException(
                "Cannot " + action + " refund request " + id + " when status is " + this.status
            );
        }
    }

    public UUID getId() { return id; }
    public UUID getPaymentId() { return paymentId; }
    public String getPaymentRef() { return paymentRef; }
    public UUID getWalletId() { return walletId; }
    public BigDecimal getRefundAmount() { return refundAmount; }
    public String getCurrency() { return currency; }
    public String getRequestedBy() { return requestedBy; }
    public String getReason() { return reason; }
    public RefundStatus getStatus() { return status; }
    public String getReviewedBy() { return reviewedBy; }
    public String getReviewNote() { return reviewNote; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getReviewedAt() { return reviewedAt; }
}