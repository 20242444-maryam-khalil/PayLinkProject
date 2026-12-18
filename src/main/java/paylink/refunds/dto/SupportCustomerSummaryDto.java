package paylink.refunds.dto;

public record SupportCustomerSummaryDto(
    Long userId,
    String externalRef,
    String fullName,
    String email,
    Long accountId,
    String accountNumber,
    String accountType,
    String accountStatus) {}
