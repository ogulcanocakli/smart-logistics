package com.smartlogistics.notification.presentation.response;

import com.smartlogistics.notification.domain.model.Channel;
import com.smartlogistics.notification.domain.model.Subscription;

import java.time.Instant;
import java.util.UUID;

public record SubscriptionResponse(UUID id, Channel channel, String target, String eventType, UUID storeId,
                                   String createdBy, Instant createdAt) {

    public static SubscriptionResponse from(Subscription s) {
        return new SubscriptionResponse(s.id(), s.channel(), s.target(), s.eventType(), s.storeId(), s.createdBy(),
                s.createdAt());
    }
}
