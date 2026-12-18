package paylink.payments.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import paylink.payments.state.PaymentStatus;

@Entity
@Table(
    name = "payments",
    indexes = {
      @Index(name = "idx_payments_ref", columnList = "payment_ref", unique = true),
      @Index(name = "idx_payments_idem_key", columnList = "idempotency_key", unique = true)
    })
public class PaymentEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "payment_ref", nullable = false, unique = true, length = 64)
  private String paymentRef;

  @Column(name = "idempotency_key", nullable = false, unique = true, length = 128)
  private String idempotencyKey;

  @Column(name = "wallet_id", nullable = false)
  private UUID walletId;

  @Column(name = "wallet_code", length = 48)
  private String walletCode;

  @Column(name = "agent_wallet_code", length = 48)
  private String agentWalletCode;

  @Column(name = "account_id")
  private UUID accountId;

  @Column(name = "biller_code", nullable = false, length = 64)
  private String billerCode;

  @Column(name = "customer_ref", nullable = false, length = 128)
  private String customerRef;

  @Column(name = "bill_amount", nullable = false, precision = 19, scale = 4)
  private BigDecimal billAmount;

  @Column(name = "fee_amount", nullable = false, precision = 19, scale = 4)
  private BigDecimal feeAmount;

  @Column(name = "total_amount", nullable = false, precision = 19, scale = 4)
  private BigDecimal totalAmount;

  @Column(name = "currency", nullable = false, length = 3)
  private String currency = "EGP";

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 32)
  private PaymentStatus status = PaymentStatus.INITIATED;

  @Column(name = "retry_count", nullable = false)
  private int retryCount = 0;

  @Column(name = "next_retry_at")
  private Instant nextRetryAt;

  @Column(name = "failure_reason", length = 500)
  private String failureReason;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt = Instant.now();

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt = Instant.now();

  @Version
  @Column(name = "version", nullable = false)
  private Long version;

  @Column(name = "agent_id")
  private Long agentId;

  protected PaymentEntity() {}

  public PaymentEntity(
      String paymentRef,
      String idempotencyKey,
      UUID walletId,
      String billerCode,
      String customerRef,
      BigDecimal billAmount,
      BigDecimal feeAmount,
      BigDecimal totalAmount,
      String currency) {
    this.paymentRef = paymentRef;
    this.idempotencyKey = idempotencyKey;
    this.walletId = walletId;
    this.billerCode = billerCode;
    this.customerRef = customerRef;
    this.billAmount = billAmount;
    this.feeAmount = feeAmount;
    this.totalAmount = totalAmount;
    this.currency = currency;
    this.status = PaymentStatus.INITIATED;
    this.createdAt = Instant.now();
    this.updatedAt = this.createdAt;
  }

  public UUID getId() {
    return id;
  }

  public String getPaymentRef() {
    return paymentRef;
  }

  public String getIdempotencyKey() {
    return idempotencyKey;
  }

  public UUID getWalletId() {
    return walletId;
  }

  public String getBillerCode() {
    return billerCode;
  }

  public String getCustomerRef() {
    return customerRef;
  }

  public BigDecimal getBillAmount() {
    return billAmount;
  }

  public BigDecimal getFeeAmount() {
    return feeAmount;
  }

  public BigDecimal getTotalAmount() {
    return totalAmount;
  }

  public String getCurrency() {
    return currency;
  }

  public PaymentStatus getStatus() {
    return status;
  }

  public void setStatus(PaymentStatus status) {
    this.status = status;
  }

  public int getRetryCount() {
    return retryCount;
  }

  public void setRetryCount(int retryCount) {
    this.retryCount = retryCount;
  }

  public Instant getNextRetryAt() {
    return nextRetryAt;
  }

  public void setNextRetryAt(Instant nextRetryAt) {
    this.nextRetryAt = nextRetryAt;
  }

  public String getFailureReason() {
    return failureReason;
  }

  public void setFailureReason(String failureReason) {
    this.failureReason = failureReason;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  public void setUpdatedAt(Instant updatedAt) {
    this.updatedAt = updatedAt;
  }

  public Long getVersion() {
    return version;
  }

  public Long getAgentId() {
    return agentId;
  }

  public void setAgentId(Long agentId) {
    this.agentId = agentId;
  }

  public String getWalletCode() {
    return walletCode;
  }

  public void setWalletCode(String walletCode) {
    this.walletCode = walletCode;
  }

  public String getAgentWalletCode() {
    return agentWalletCode;
  }

  public void setAgentWalletCode(String agentWalletCode) {
    this.agentWalletCode = agentWalletCode;
  }

  public UUID getAccountId() {
    return accountId;
  }

  public void setAccountId(UUID accountId) {
    this.accountId = accountId;
  }
}
