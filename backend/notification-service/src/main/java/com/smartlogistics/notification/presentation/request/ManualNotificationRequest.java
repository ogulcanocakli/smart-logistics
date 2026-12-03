package com.smartlogistics.notification.presentation.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ManualNotificationRequest(
        @NotBlank @Size(max = 320) String recipient,
        @NotBlank @Size(max = 150) String subject,
        @NotBlank @Size(max = 1900) String body) {
}
