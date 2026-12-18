package paylink.refunds.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record SupportLedgerEntryDto(
    String transactionRef,
    String txType,
    String txStatus,
    String entryType,
    String walletCode,
    BigDecimal amount,
    BigDecimal feeAmount,
    BigDecimal balanceAfter,
    String currency,
    String description,
    Instant occurredAt) {}
