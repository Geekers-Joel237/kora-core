package com.geekersjoel237.koracore.payment.adapters.in.rest.api.reverse;

import jakarta.validation.constraints.NotBlank;

public record ReverseRequest(
        @NotBlank(message = "Reason is required for reversal — audit trail obligation")
        String reason
) {
}
