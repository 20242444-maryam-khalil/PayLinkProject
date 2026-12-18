package paylink.payments.idempotency;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import paylink.payments.state.PaymentStatus;

@Entity
@Table(
    name = "idempotency_records",
    indexes = {@Index(name = "idx_idem_key", columnList = "idempotency_key", unique = true)})
public class IdempotencyRecordEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "idempotency_key", nullable = false, unique = true, length = 128)
  private String idempotencyKey;

  @Column(name = "request_hash", nullable = false, length = 64)
  private String requestHash;

  @Column(name = "payment_ref", nullable = false, length = 64)
  private String paymentRef;

  @Enumerated(EnumType.STRING)
  @Column(name = "response_status", nullable = false, length = 32)
  private PaymentStatus responseStatus;

  @Column(name = "response_payload", nullable = false, columnDefinition = "TEXT")
  private String responsePayload;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt = Instant.now();

  protected IdempotencyRecordEntity() {}

  public IdempotencyRecordEntity(
      String idempotencyKey,
      String requestHash,
      String paymentRef,
      PaymentStatus responseStatus,
      String responsePayload) {
    this.idempotencyKey = idempotencyKey;
    this.requestHash = requestHash;
    this.paymentRef = paymentRef;
    this.responseStatus = responseStatus;
    this.responsePayload = responsePayload;
    this.createdAt = Instant.now();
  }

  public UUID getId() {
    return id;
  }

  public String getIdempotencyKey() {
    return idempotencyKey;
  }

  public String getRequestHash() {
    return requestHash;
  }

  public String getPaymentRef() {
    return paymentRef;
  }

  public PaymentStatus getResponseStatus() {
    return responseStatus;
  }

  public String getResponsePayload() {
    return responsePayload;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public void setPaymentRef(String paymentRef) {
    this.paymentRef = paymentRef;
  }

  public void setResponseStatus(PaymentStatus responseStatus) {
    this.responseStatus = responseStatus;
  }

  public void setResponsePayload(String responsePayload) {
    this.responsePayload = responsePayload;
  }
}
