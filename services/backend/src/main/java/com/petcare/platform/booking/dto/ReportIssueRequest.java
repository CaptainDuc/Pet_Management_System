package com.petcare.platform.booking.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ReportIssueRequest(
        @NotBlank(message = "Vui lòng nhập lời nhắn") @Size(max = 2000) String message
) {
}
