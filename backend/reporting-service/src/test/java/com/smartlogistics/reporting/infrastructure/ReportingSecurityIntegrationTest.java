package com.smartlogistics.reporting.infrastructure;

import org.springframework.context.ApplicationContext;
import com.smartlogistics.security.testing.RestContract;
import com.smartlogistics.reporting.AbstractIntegrationTest;
import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.testing.PermissionMatrix.Endpoint;
import com.smartlogistics.security.testing.TestTokens;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static com.smartlogistics.security.testing.PermissionMatrix.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class ReportingSecurityIntegrationTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ApplicationContext context;

    @Test
    void restAndPermissionContractIsStable() throws Exception {
        RestContract.verify(context);
    }

    @Test
    void everyEndpointEnforcesItsPermission() throws Exception {
        verify(mvc, List.of(
                Endpoint.get("/api/v1/reports/dashboard", Permissions.REPORT_READ),
                Endpoint.get("/api/v1/reports/orders/status", Permissions.REPORT_READ),
                Endpoint.get("/api/v1/reports/orders/daily", Permissions.REPORT_READ),
                Endpoint.get("/api/v1/reports/stock/warehouses", Permissions.REPORT_READ),
                Endpoint.get("/api/v1/reports/shipments/performance", Permissions.REPORT_READ),
                Endpoint.get("/api/v1/reports/admin/rebuild", Permissions.REPORT_ADMIN)));
    }

    /** Tetikleyici matriste ayri denenir: izinli cagri gercek bir yeniden olusturma baslatirdi. */
    @Test
    void theRebuildTriggerIsAdminOnly() throws Exception {
        mvc.perform(post("/api/v1/reports/admin/rebuild").header("Authorization", "")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/reports/admin/rebuild").header("Authorization",
                        TestTokens.bearer(TestTokens.withPermissions(Permissions.REPORT_READ)))).andExpect(status().isForbidden());
    }
}
