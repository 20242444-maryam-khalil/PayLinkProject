package paylink.refunds.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import paylink.payments.state.PaymentStatus;

public record SupportPaymentDetailsResponse(
    UUID id,
    String paymentRef,
    UUID walletId,
    String customerRef,
    BigDecimal billAmount,
    BigDecimal feeAmount,
    BigDecimal totalAmount,
    String currency,
    PaymentStatus status,
    int retryCount,
    String failureReason,
    Instant createdAt,
    Instant updatedAt,
    SupportCustomerSummaryDto customer,
    SupportBillerSummaryDto biller,
    List<PaymentHistoryEntryDto> history,
    List<SupportLedgerEntryDto> ledgerEntries,
    List<SupportRetryAttemptDto> retryAttempts) {}
