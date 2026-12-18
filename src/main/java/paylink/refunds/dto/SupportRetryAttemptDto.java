package paylink.refunds.dto;

import java.time.Instant;

public record SupportRetryAttemptDto(
    int attemptNumber,
    String status,
    Instant scheduledAt,
    Instant executedAt,
    String outcome,
    String notes) {}
