package com.smartlogistics.notification.application;

import com.smartlogistics.events.EventTypes;
import com.smartlogistics.notification.application.service.NotificationTemplates;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class NotificationTemplatesTest {

    @Test
    void everySupportedEventRendersASubjectAndBody() {
        for (String type : NotificationTemplates.supportedEventTypes()) {
            var rendered = NotificationTemplates.render(type, "ORD-1", "INSUFFICIENT_STOCK").orElseThrow();
            assertThat(rendered.subject()).contains("ORD-1").doesNotContain("{");
            assertThat(rendered.body()).contains("ORD-1");
        }
    }

    @Test
    void onlyCustomerFacingOrderEventsAreSupported() {
        assertThat(NotificationTemplates.supportedEventTypes()).containsExactlyInAnyOrder(EventTypes.ORDER_CREATED,
                EventTypes.ORDER_FAILED, EventTypes.ORDER_CANCELLED, EventTypes.ORDER_SHIPPED,
                EventTypes.ORDER_DELIVERED);
        assertThat(NotificationTemplates.render(EventTypes.STOCK_ADJUSTED, "x", null)).isEmpty();
        assertThat(NotificationTemplates.supports(EventTypes.ORDER_CONFIRMED)).isFalse();
    }

    @Test
    void freeTextIsStrippedOfLineBreaksAndControlCharactersToPreventHeaderInjection() {
        String evil = "stock\r\nBcc: attacker@evil.example\u0000‮ done";

        var rendered = NotificationTemplates.render(EventTypes.ORDER_CANCELLED, "ORD-1\r\nX-Injected: 1", evil)
                .orElseThrow();

        assertThat(rendered.subject()).doesNotContain("\r").doesNotContain("\n");
        assertThat(rendered.body()).doesNotContain("\r").doesNotContain("\n").doesNotContain("\u0000")
                .doesNotContain("‮");
    }

    @Test
    void longReasonsAreTruncated() {
        var rendered = NotificationTemplates.render(EventTypes.ORDER_FAILED, "ORD-1", "x".repeat(5000)).orElseThrow();

        assertThat(rendered.body().length()).isLessThan(400);
    }

    @Test
    void aMissingOrderNumberOrReasonStillRenders() {
        assertThat(NotificationTemplates.render(EventTypes.ORDER_FAILED, null, null)).isPresent();
        assertThat(NotificationTemplates.render(EventTypes.ORDER_SHIPPED, "ORD-9", null).orElseThrow().body())
                .doesNotContain("null");
    }
}
