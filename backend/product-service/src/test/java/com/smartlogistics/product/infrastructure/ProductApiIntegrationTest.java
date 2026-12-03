package com.smartlogistics.product.infrastructure;

import com.smartlogistics.security.testing.TestSecurityConfiguration;
import org.springframework.context.annotation.Import;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Gercek PostgreSQL + Flyway migration ile uctan uca API testi. */
@SpringBootTest(properties = "messaging.outbox.relay.enabled=false")
@Import(TestSecurityConfiguration.class)
@AutoConfigureMockMvc
@Testcontainers
class ProductApiIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    MockMvc mvc;

    private static String productJson(String sku, String barcode, String categoryId) {
        return """
                {"sku":"%s","barcode":%s,"name":"Tam Yagli Sut 1L","categoryId":%s,"unit":"PIECE","active":true}
                """.formatted(sku, barcode == null ? "null" : "\"" + barcode + "\"",
                categoryId == null ? "null" : "\"" + categoryId + "\"");
    }

    private String createCategory(String name) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/categories").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated()).andReturn();
        String body = result.getResponse().getContentAsString();
        return body.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
    }

    @Test
    void productLifecycle() throws Exception {
        String categoryId = createCategory("Sut Urunleri-" + UUID.randomUUID());

        MvcResult created = mvc.perform(post("/api/v1/products").contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("mig-20001", "8690000020001", categoryId)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", containsString("/api/v1/products/")))
                .andExpect(jsonPath("$.sku").value("MIG-20001"))
                .andExpect(jsonPath("$.version").value(0))
                .andReturn();
        String id = created.getResponse().getContentAsString().replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");

        mvc.perform(get("/api/v1/products/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.barcode").value("8690000020001"));

        mvc.perform(get("/api/v1/products").param("q", "mig-20001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.totalElements").value(1));

        mvc.perform(put("/api/v1/products/" + id).contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("MIG-20001", "8690000020001", categoryId).replace("Tam Yagli", "Yarim Yagli")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Yarim Yagli Sut 1L"))
                .andExpect(jsonPath("$.version").value(1));

        mvc.perform(delete("/api/v1/products/" + id)).andExpect(status().isNoContent());
        mvc.perform(delete("/api/v1/products/" + id)).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/products/" + id)).andExpect(jsonPath("$.active").value(false));
    }

    @Test
    void duplicateSkuReturnsConflictProblemDetail() throws Exception {
        mvc.perform(post("/api/v1/products").contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("DUP-1", null, null)))
                .andExpect(status().isCreated());

        mvc.perform(post("/api/v1/products").contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("dup-1", null, null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Duplicate resource"));
    }

    @Test
    void invalidRequestReturnsValidationErrors() throws Exception {
        mvc.perform(post("/api/v1/products").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sku\":\"\",\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.errors").isNotEmpty());
    }

    @Test
    void unknownProductReturnsNotFound() throws Exception {
        mvc.perform(get("/api/v1/products/" + UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void unknownCategoryIsRejected() throws Exception {
        mvc.perform(post("/api/v1/products").contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("CAT-X", null, UUID.randomUUID().toString())))
                .andExpect(status().isNotFound());
    }

    @Test
    void listWithoutAnyFilterWorks() throws Exception {
        mvc.perform(post("/api/v1/products").contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("LIST-ALL-1", null, null)))
                .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isNotEmpty());
        mvc.perform(get("/api/v1/products").param("active", "true").param("sort", "sku,asc"))
                .andExpect(status().isOk());
    }

    @Test
    void searchByBarcodeFindsExactMatch() throws Exception {
        mvc.perform(post("/api/v1/products").contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("BARCODE-1", "8690000099999", null)))
                .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/products").param("q", "8690000099999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].sku").value("BARCODE-1"));
    }
}
