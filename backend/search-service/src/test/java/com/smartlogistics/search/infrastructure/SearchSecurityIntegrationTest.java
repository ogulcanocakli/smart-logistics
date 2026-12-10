package com.smartlogistics.search.infrastructure;

import org.springframework.context.ApplicationContext;
import com.smartlogistics.security.testing.RestContract;
import com.smartlogistics.search.AbstractIntegrationTest;
import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.testing.PermissionMatrix.Endpoint;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static com.smartlogistics.security.testing.PermissionMatrix.verify;

@AutoConfigureMockMvc
class SearchSecurityIntegrationTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ApplicationContext context;

    @Test
    void restAndPermissionContractIsStable() throws Exception {
        RestContract.verify(context);
    }

    @Test
    void everyEndpointEnforcesItsPermission() throws Exception {
        verify(mvc, List.of(
                Endpoint.get("/api/v1/search/products", Permissions.SEARCH_READ),
                Endpoint.get("/api/v1/search/orders", Permissions.SEARCH_READ),
                Endpoint.get("/api/v1/search/shipments", Permissions.SEARCH_READ),
                Endpoint.get("/api/v1/search/admin/rebuild", Permissions.SEARCH_ADMIN),
                Endpoint.get("/api/v1/search/admin/indices", Permissions.SEARCH_ADMIN)));
    }

    /** Yeniden olusturma tetikleyicisi matriste ayri denenir: izinli cagri gercek bir rebuild baslatirdi. */
    @Test
    void theRebuildTriggerIsAdminOnly() throws Exception {
        var request = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/search/admin/rebuild");
        mvc.perform(request.header("Authorization", "")).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/search/admin/rebuild")
                        .header("Authorization", com.smartlogistics.security.testing.TestTokens.bearer(
                                com.smartlogistics.security.testing.TestTokens.withPermissions(Permissions.SEARCH_READ))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
    }
}
