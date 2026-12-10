package com.smartlogistics.inventory.infrastructure;

import org.springframework.context.ApplicationContext;
import com.smartlogistics.security.testing.RestContract;
import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.testing.PermissionMatrix.Endpoint;
import com.smartlogistics.security.testing.TestTokens;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static com.smartlogistics.security.testing.PermissionMatrix.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class InventorySecurityIntegrationTest extends AbstractIntegrationTest {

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
                Endpoint.get("/api/v1/inventory", Permissions.INVENTORY_READ),
                Endpoint.get("/api/v1/inventory/" + id + "/" + id, Permissions.INVENTORY_READ),
                Endpoint.post("/api/v1/inventory/adjustments", "{}", Permissions.INVENTORY_ADJUST),
                Endpoint.post("/api/v1/inventory/reservations", "{}", Permissions.INVENTORY_RESERVE),
                Endpoint.get("/api/v1/inventory/reservations?orderId=" + id, Permissions.INVENTORY_READ),
                Endpoint.get("/api/v1/inventory/reservations/" + id, Permissions.INVENTORY_READ),
                Endpoint.post("/api/v1/inventory/reservations/" + id + "/release", null, Permissions.INVENTORY_RESERVE),
                Endpoint.post("/api/v1/inventory/orders/" + id + "/reservations/release", null,
                        Permissions.INVENTORY_RESERVE),
                Endpoint.get("/api/v1/inventory/movements", Permissions.INVENTORY_READ)));
    }

    /** Blueprint test #8: yetkisiz kullanici stok duzeltmesi yapamaz (okuma/rezervasyon yetkisi yetmez). */
    @Test
    void aUserWithoutTheAdjustPermissionCannotChangeStockEvenWithEverythingElse() throws Exception {
        List<String> everythingButAdjust = Permissions.all().stream().filter(p -> !p.equals(Permissions.INVENTORY_ADJUST))
                .toList();
        String body = "{\"warehouseId\":\"" + UUID.randomUUID() + "\",\"productId\":\"" + UUID.randomUUID()
                + "\",\"type\":\"IN\",\"quantity\":100}";

        mvc.perform(post("/api/v1/inventory/adjustments").contentType(MediaType.APPLICATION_JSON).content(body)
                        .header(HttpHeaders.AUTHORIZATION,
                                TestTokens.bearer(TestTokens.builder().permissions(everythingButAdjust).build())))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/inventory/adjustments").contentType(MediaType.APPLICATION_JSON).content(body)
                        .header(HttpHeaders.AUTHORIZATION,
                                TestTokens.bearer(TestTokens.withPermissions(Permissions.INVENTORY_ADJUST))))
                .andExpect(status().isCreated());
    }
}
