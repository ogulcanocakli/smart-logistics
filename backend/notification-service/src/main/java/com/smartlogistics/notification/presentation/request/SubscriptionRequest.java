package com.smartlogistics.notification.presentation.request;

import com.smartlogistics.notification.domain.model.Channel;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/** {@code storeId} bos ise tum magazalar. IN_APP icin {@code target} kullanici kimligidir (UUID). */
public record SubscriptionRequest(
        @NotNull Channel channel,
        @NotBlank @Size(max = 320) String target,
        @NotBlank @Size(max = 64) String eventType,
        UUID storeId) {
}
