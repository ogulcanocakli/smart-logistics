package com.smartlogistics.notification.infrastructure;

import com.jayway.jsonpath.JsonPath;
import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.testing.TestTokens;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class NotificationApiIntegrationTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;

    @BeforeEach
    void clean() {
        jdbc.sql("DELETE FROM notifications").update();
        jdbc.sql("DELETE FROM notification_subscriptions").update();
    }

    private ResultActions postJson(String path, String json) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static String subscription(String channel, String target, String eventType, String storeId) {
        return "{\"channel\":\"" + channel + "\",\"target\":\"" + target + "\",\"eventType\":\"" + eventType + "\""
                + (storeId == null ? "" : ",\"storeId\":\"" + storeId + "\"") + "}";
    }

    // ------------------------------------------------------------------ elle kuyruga alma

    @Test
    void aManualEmailTaskIsQueuedAsPendingWith202() throws Exception {
        postJson("/api/v1/notifications", "{\"recipient\":\"ops@example.com\",\"subject\":\"Hello\",\"body\":\"World\"}")
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.channel").value("EMAIL")).andExpect(jsonPath("$.eventType").value("MANUAL"))
                .andExpect(jsonPath("$.attempts").value(0)).andExpect(jsonPath("$.queuedAt").doesNotExist());

        assertThat(jdbc.sql("SELECT count(*) FROM notifications WHERE status = 'PENDING'").query(Long.class).single())
                .isEqualTo(1);
    }

    @Test
    void manualTasksAreValidatedAndSanitized() throws Exception {
        postJson("/api/v1/notifications", "{\"recipient\":\"not-an-email\",\"subject\":\"s\",\"body\":\"b\"}")
                .andExpect(status().isBadRequest());
        postJson("/api/v1/notifications", "{\"recipient\":\"a@b.co\\r\\nBcc:x@y.zz\",\"subject\":\"s\",\"body\":\"b\"}")
                .andExpect(status().isBadRequest());
        postJson("/api/v1/notifications", "{\"recipient\":\"a@example.com\",\"subject\":\"\",\"body\":\"b\"}")
                .andExpect(status().isBadRequest());
        postJson("/api/v1/notifications", "{}").andExpect(status().isBadRequest());

        var result = postJson("/api/v1/notifications", "{\"recipient\":\"a@example.com\","
                + "\"subject\":\"Hi\\r\\nBcc: evil@example.com\",\"body\":\"line1\\nline2\"}")
                .andExpect(status().isAccepted()).andReturn();
        String body = result.getResponse().getContentAsString();
        assertThat((String) JsonPath.read(body, "$.subject")).doesNotContain("\r").doesNotContain("\n");
        assertThat((String) JsonPath.read(body, "$.body")).contains("line1\nline2");
    }

    // ------------------------------------------------------------------ sorgulama / yeniden deneme

    @Test
    void notificationsCanBeListedFilteredAndFetched() throws Exception {
        postJson("/api/v1/notifications", "{\"recipient\":\"a@example.com\",\"subject\":\"One\",\"body\":\"b\"}");
        postJson("/api/v1/notifications", "{\"recipient\":\"b@example.com\",\"subject\":\"Two\",\"body\":\"b\"}");
        jdbc.sql("UPDATE notifications SET status = 'SENT' WHERE subject = 'Two'").update();

        mvc.perform(get("/api/v1/notifications")).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(get("/api/v1/notifications").param("status", "SENT")).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].subject").value("Two"));
        mvc.perform(get("/api/v1/notifications").param("eventType", "NOPE")).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/v1/notifications").param("status", "BOGUS")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/notifications").param("size", "0")).andExpect(status().isBadRequest());

        String id = jdbc.sql("SELECT CAST(id AS text) FROM notifications WHERE subject = 'One'").query(String.class).single();
        mvc.perform(get("/api/v1/notifications/" + id)).andExpect(status().isOk()).andExpect(jsonPath("$.subject").value("One"));
        mvc.perform(get("/api/v1/notifications/" + UUID.randomUUID())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/notifications/not-a-uuid")).andExpect(status().isBadRequest());
    }

    @Test
    void onlyFailedNotificationsCanBeRetried() throws Exception {
        postJson("/api/v1/notifications", "{\"recipient\":\"a@example.com\",\"subject\":\"S\",\"body\":\"b\"}");
        String id = jdbc.sql("SELECT CAST(id AS text) FROM notifications").query(String.class).single();

        for (String state : new String[] {"PENDING", "QUEUED", "SENT"}) {
            jdbc.sql("UPDATE notifications SET status = '" + state + "'").update();
            postJson("/api/v1/notifications/" + id + "/retry", "{}").andExpect(status().isConflict());
        }
        jdbc.sql("UPDATE notifications SET status = 'FAILED', attempts = 3, last_error = 'boom'").update();

        postJson("/api/v1/notifications/" + id + "/retry", "{}").andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.attempts").value(0));
        postJson("/api/v1/notifications/" + UUID.randomUUID() + "/retry", "{}").andExpect(status().isNotFound());
    }

    @Test
    void templatesListTheSupportedEventsReadOnly() throws Exception {
        mvc.perform(get("/api/v1/notifications/templates")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$[*].eventType", hasItem("OrderShipped")))
                .andExpect(jsonPath("$[0].subjectTemplate", containsString("{orderNumber}")));
    }

    // ------------------------------------------------------------------ abonelikler

    @Test
    void subscriptionsCanBeCreatedListedAndDeleted() throws Exception {
        String store = UUID.randomUUID().toString();
        var result = postJson("/api/v1/notifications/subscriptions", subscription("EMAIL", "Ops@Example.com", "OrderShipped", store))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.target").value("ops@example.com"))
                .andExpect(jsonPath("$.storeId").value(store)).andExpect(jsonPath("$.createdBy").value("admin@test.local"))
                .andReturn();
        String id = JsonPath.read(result.getResponse().getContentAsString(), "$.id");

        mvc.perform(get("/api/v1/notifications/subscriptions")).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(id)));
        mvc.perform(delete("/api/v1/notifications/subscriptions/" + id)).andExpect(status().isNoContent());
        mvc.perform(delete("/api/v1/notifications/subscriptions/" + id)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/notifications/subscriptions")).andExpect(jsonPath("$[*].id", not(hasItem(id))));
    }

    @Test
    void duplicateSubscriptionsAreRejectedIncludingCaseVariantsAndAllStoresDiffersFromOneStore() throws Exception {
        postJson("/api/v1/notifications/subscriptions", subscription("EMAIL", "ops@example.com", "OrderShipped", null))
                .andExpect(status().isCreated());

        postJson("/api/v1/notifications/subscriptions", subscription("EMAIL", "OPS@example.com", "OrderShipped", null))
                .andExpect(status().isConflict());
        postJson("/api/v1/notifications/subscriptions",
                subscription("EMAIL", "ops@example.com", "OrderShipped", UUID.randomUUID().toString()))
                .andExpect(status().isCreated());
        postJson("/api/v1/notifications/subscriptions", subscription("EMAIL", "ops@example.com", "OrderDelivered", null))
                .andExpect(status().isCreated());
    }

    @Test
    void subscriptionInputIsValidated() throws Exception {
        postJson("/api/v1/notifications/subscriptions", subscription("EMAIL", "bad", "OrderShipped", null))
                .andExpect(status().isBadRequest());
        postJson("/api/v1/notifications/subscriptions", subscription("EMAIL", "a@example.com", "StockAdjusted", null))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value(containsString("Unsupported")));
        postJson("/api/v1/notifications/subscriptions", subscription("IN_APP", "not-a-uuid", "OrderShipped", null))
                .andExpect(status().isBadRequest());
        postJson("/api/v1/notifications/subscriptions", subscription("SMS", "5551234", "OrderShipped", null))
                .andExpect(status().isBadRequest());
        postJson("/api/v1/notifications/subscriptions", "{}").andExpect(status().isBadRequest());
        postJson("/api/v1/notifications/subscriptions", subscription("IN_APP", UUID.randomUUID().toString(), "OrderShipped", null))
                .andExpect(status().isCreated());
    }

    // ------------------------------------------------------------------ gelen kutusu

    private String inboxToken(UUID user) {
        return TestTokens.bearer(TestTokens.builder().subject(user.toString()).email("u@test.local")
                .permissions(List.of(Permissions.NOTIFICATION_INBOX)).build());
    }

    private String insertInApp(UUID user, String subject) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO notifications (id, event_type, channel, recipient, subject, body, status, created_at, "
                        + "sent_at, updated_at) VALUES (:id, 'OrderShipped', 'IN_APP', :user, :subject, 'body', 'SENT', "
                        + "now(), now(), now())").param("id", id).param("user", user.toString()).param("subject", subject)
                .update();
        return id.toString();
    }

    @Test
    void usersOnlySeeAndReadTheirOwnInbox() throws Exception {
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        String forAlice = insertInApp(alice, "For Alice");
        String forBob = insertInApp(bob, "For Bob");

        mvc.perform(get("/api/v1/notifications/inbox").header(HttpHeaders.AUTHORIZATION, inboxToken(alice)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].subject").value("For Alice"))
                .andExpect(content().string(not(containsString("For Bob"))));
        // baskasinin bildirimi: yok gibi
        mvc.perform(post("/api/v1/notifications/inbox/" + forBob + "/read").header(HttpHeaders.AUTHORIZATION, inboxToken(alice)))
                .andExpect(status().isNotFound());
        assertThat(jdbc.sql("SELECT count(*) FROM notifications WHERE id = CAST(:i AS uuid) AND read_at IS NOT NULL")
                .param("i", forBob).query(Long.class).single()).isZero();

        mvc.perform(post("/api/v1/notifications/inbox/" + forAlice + "/read").header(HttpHeaders.AUTHORIZATION, inboxToken(alice)))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/notifications/inbox").param("unreadOnly", "true")
                        .header(HttpHeaders.AUTHORIZATION, inboxToken(alice))).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/v1/notifications/inbox").header(HttpHeaders.AUTHORIZATION, inboxToken(alice)))
                .andExpect(jsonPath("$.content[0].readAt").isNotEmpty());
    }

    @Test
    void emailTasksAreNeverVisibleThroughTheInboxEvenToTheirRecipient() throws Exception {
        UUID user = UUID.randomUUID();
        jdbc.sql("INSERT INTO notifications (id, event_type, channel, recipient, subject, body, status, created_at, "
                + "updated_at) VALUES (gen_random_uuid(), 'MANUAL', 'EMAIL', :user, 'mail', 'b', 'PENDING', now(), now())")
                .param("user", user.toString()).update();

        mvc.perform(get("/api/v1/notifications/inbox").header(HttpHeaders.AUTHORIZATION, inboxToken(user)))
                .andExpect(jsonPath("$.totalElements").value(0));
    }
}
