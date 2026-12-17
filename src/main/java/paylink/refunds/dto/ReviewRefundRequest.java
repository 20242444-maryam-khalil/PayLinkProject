package paylink.refunds.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ReviewRefundRequest(
    @NotBlank @Size(max = 128) String reviewerId,
    @Size(max = 500) String note
) {
}