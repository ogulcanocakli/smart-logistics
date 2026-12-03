package com.smartlogistics.notification.application.service;

import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.OrderEvents;
import com.smartlogistics.notification.domain.model.Channel;
import com.smartlogistics.notification.domain.model.Notification;
import com.smartlogistics.notification.domain.model.Subscription;
import com.smartlogistics.notification.domain.repository.NotificationRepository;
import com.smartlogistics.notification.domain.repository.SubscriptionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Siparis event'lerini bildirim gorevlerine cevirir. Inbox transaction'i icinde calisir: event'in "islendi"
 * kaydi ile uretilen satirlar birlikte commit olur. (eventId, abonelik) basina en fazla bir satir (dedupe_key).
 */
@Service
public class EventNotificationService {

    private static final Logger log = LoggerFactory.getLogger(EventNotificationService.class);

    private final SubscriptionRepository subscriptions;
    private final NotificationRepository notifications;
    private final Clock clock;

    public EventNotificationService(SubscriptionRepository subscriptions, NotificationRepository notifications,
                                    Clock clock) {
        this.subscriptions = subscriptions;
        this.notifications = notifications;
        this.clock = clock;
    }

    public void onOrderCreated(EventEnvelope<OrderEvents.OrderCreated> e) {
        OrderEvents.OrderCreated p = e.payload();
        handle(e, EventTypes.ORDER_CREATED, p.orderId(), p.orderNumber(), p.storeId(), null);
    }

    public void onOrderFailed(EventEnvelope<OrderEvents.OrderFailed> e) {
        OrderEvents.OrderFailed p = e.payload();
        handle(e, EventTypes.ORDER_FAILED, p.orderId(), p.orderNumber(), p.storeId(), p.reason());
    }

    public void onOrderCancelled(EventEnvelope<OrderEvents.OrderCancelled> e) {
        OrderEvents.OrderCancelled p = e.payload();
        handle(e, EventTypes.ORDER_CANCELLED, p.orderId(), p.orderNumber(), p.storeId(), p.reason());
    }

    public void onOrderShipped(EventEnvelope<OrderEvents.OrderShipped> e) {
        OrderEvents.OrderShipped p = e.payload();
        handle(e, EventTypes.ORDER_SHIPPED, p.orderId(), p.orderNumber(), p.storeId(), null);
    }

    public void onOrderDelivered(EventEnvelope<OrderEvents.OrderDelivered> e) {
        OrderEvents.OrderDelivered p = e.payload();
        handle(e, EventTypes.ORDER_DELIVERED, p.orderId(), p.orderNumber(), p.storeId(), null);
    }

    private void handle(EventEnvelope<?> envelope, String eventType, UUID orderId, String orderNumber, UUID storeId,
                        String reason) {
        NotificationTemplates.Rendered content = NotificationTemplates.render(eventType, orderNumber, reason)
                .orElseThrow(() -> new IllegalStateException("No template for " + eventType));
        List<Subscription> matching = subscriptions.findMatching(eventType, storeId);
        Instant now = Instant.now(clock);
        int created = 0;
        for (Subscription s : matching) {
            String dedupe = envelope.eventId() + ":" + s.id();
            Notification n = s.channel() == Channel.IN_APP
                    ? Notification.inApp(dedupe, eventType, envelope.eventId(), envelope.correlationId(), s.target(),
                            content.subject(), content.body(), orderId, storeId, now)
                    : Notification.email(dedupe, eventType, envelope.eventId(), envelope.correlationId(), s.target(),
                            content.subject(), content.body(), orderId, storeId, now);
            if (notifications.insert(n)) {
                created++;
            }
        }
        log.info("Event {} ({}) matched {} subscription(s), created {} notification(s)", eventType,
                envelope.eventId(), matching.size(), created);
    }
}
