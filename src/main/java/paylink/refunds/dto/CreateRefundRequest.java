package paylink.refunds.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateRefundRequest(
    @NotBlank @Size(max = 128) String requestedBy,
    @NotBlank @Size(max = 500) String reason
) {
}