package com.smartlogistics.notification.infrastructure;

import org.springframework.context.ApplicationContext;
import com.smartlogistics.security.testing.RestContract;
import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.testing.PermissionMatrix.Endpoint;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static com.smartlogistics.security.testing.PermissionMatrix.verify;

@AutoConfigureMockMvc
class NotificationSecurityIntegrationTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ApplicationContext context;

    @Test
    void restAndPermissionContractIsStable() throws Exception {
        RestContract.verify(context);
    }

    @Test
    void everyEndpointEnforcesItsPermission() throws Exception {
        String id = UUID.randomUUID().toString();
        verify(mvc, List.of(
                Endpoint.get("/api/v1/notifications", Permissions.NOTIFICATION_MANAGE),
                Endpoint.get("/api/v1/notifications/" + id, Permissions.NOTIFICATION_MANAGE),
                Endpoint.post("/api/v1/notifications", "{}", Permissions.NOTIFICATION_MANAGE),
                Endpoint.post("/api/v1/notifications/" + id + "/retry", null, Permissions.NOTIFICATION_MANAGE),
                Endpoint.get("/api/v1/notifications/templates", Permissions.NOTIFICATION_MANAGE),
                Endpoint.get("/api/v1/notifications/subscriptions", Permissions.NOTIFICATION_MANAGE),
                Endpoint.post("/api/v1/notifications/subscriptions", "{}", Permissions.NOTIFICATION_MANAGE),
                Endpoint.delete("/api/v1/notifications/subscriptions/" + id, Permissions.NOTIFICATION_MANAGE),
                Endpoint.get("/api/v1/notifications/inbox", Permissions.NOTIFICATION_INBOX),
                Endpoint.post("/api/v1/notifications/inbox/" + id + "/read", null, Permissions.NOTIFICATION_INBOX)));
    }
}
