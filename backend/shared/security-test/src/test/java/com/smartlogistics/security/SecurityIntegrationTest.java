package com.smartlogistics.security;

import com.smartlogistics.security.sample.DecoderOnlyConfig;
import com.smartlogistics.security.sample.SampleApp;
import com.smartlogistics.security.testing.TestKeys;
import com.smartlogistics.security.testing.TestTokens;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Auto-configuration uctan uca: gercek decoder, filtre zinciri, method security ve Problem Details yanitlari. */
@SpringBootTest(classes = SampleApp.class)
@AutoConfigureMockMvc
@Import(DecoderOnlyConfig.class)
class SecurityIntegrationTest {

    @Autowired MockMvc mvc;

    private ResultActions getWith(String path, String token) throws Exception {
        var request = get(path);
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token));
        }
        return mvc.perform(request);
    }

    // ------------------------------------------------------------------ kimlik dogrulama (401)

    @Test
    void noTokenIsUnauthorizedWithAProblemDetailBody() throws Exception {
        getWith("/sample/products", null).andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401)).andExpect(jsonPath("$.title").value("Unauthorized"));
    }

    @Test
    void everyKindOfBadTokenIsUnauthorizedAndDoesNotLeakTheReason() throws Exception {
        List<String> bad = List.of(
                "garbage",
                TestTokens.builder().expired().permissions(List.of("product:read")).build(),
                TestTokens.builder().issuer("https://evil.example").permissions(List.of("product:read")).build(),
                TestTokens.builder().audience("other-api").permissions(List.of("product:read")).build(),
                TestTokens.builder().signedWith((java.security.interfaces.RSAPrivateKey) TestKeys.generate().getPrivate())
                        .permissions(List.of("product:read")).build(),
                TestTokens.builder().permissions(List.of("product:read")).buildUnsigned(),
                TestTokens.builder().permissions(List.of("product:read")).buildHmacWithPublicKeyAsSecret());
        for (String token : bad) {
            getWith("/sample/products", token).andExpect(status().isUnauthorized())
                    .andExpect(content().string(not(containsString("expired"))))
                    .andExpect(content().string(not(containsString("signature"))))
                    .andExpect(content().string(not(containsString("audience"))))
                    .andExpect(jsonPath("$.detail").value("Authentication is required or the token is invalid."));
        }
    }

    @Test
    void aMalformedAuthorizationHeaderIsUnauthorized() throws Exception {
        mvc.perform(get("/sample/products").header(HttpHeaders.AUTHORIZATION, "Basic dXNlcjpwYXNz"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/sample/products").header(HttpHeaders.AUTHORIZATION, "Bearer")).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ yetkilendirme (403) ve basari

    @Test
    void validTokenWithoutThePermissionIsForbidden() throws Exception {
        getWith("/sample/products", TestTokens.withPermissions(Permissions.ORDER_READ)).andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(403)).andExpect(jsonPath("$.title").value("Forbidden"));
    }

    @Test
    void validTokenWithoutAnyPermissionIsForbidden() throws Exception {
        getWith("/sample/products", TestTokens.builder().build()).andExpect(status().isForbidden());
    }

    @Test
    void validTokenWithThePermissionSucceeds() throws Exception {
        getWith("/sample/products", TestTokens.withPermissions(Permissions.PRODUCT_READ)).andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value("read"));
    }

    @Test
    void readPermissionDoesNotImplyWritePermission() throws Exception {
        mvc.perform(post("/sample/products").header(HttpHeaders.AUTHORIZATION,
                TestTokens.bearer(TestTokens.withPermissions(Permissions.PRODUCT_READ)))).andExpect(status().isForbidden());
        mvc.perform(post("/sample/products").header(HttpHeaders.AUTHORIZATION,
                TestTokens.bearer(TestTokens.withPermissions(Permissions.PRODUCT_WRITE)))).andExpect(status().isOk());
    }

    @Test
    void authorizationIsCheckedBeforeBodyValidationSoNoSchemaDetailsLeakToUnauthorizedUsers() throws Exception {
        String reader = TestTokens.bearer(TestTokens.withPermissions(Permissions.PRODUCT_READ));
        String writer = TestTokens.bearer(TestTokens.withPermissions(Permissions.PRODUCT_WRITE));

        // gecersiz govde + yetkisiz kullanici: 403 (400 degil, dogrulama ayrintisi yok)
        mvc.perform(post("/sample/validated").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .header(HttpHeaders.AUTHORIZATION, reader))
                .andExpect(status().isForbidden()).andExpect(content().string(not(containsString("name"))));
        mvc.perform(post("/sample/validated").contentType(MediaType.APPLICATION_JSON).content("not json")
                .header(HttpHeaders.AUTHORIZATION, reader)).andExpect(status().isForbidden());
        // yetkili kullanici: dogrulama hatasi 400
        mvc.perform(post("/sample/validated").contentType(MediaType.APPLICATION_JSON).content("{}")
                .header(HttpHeaders.AUTHORIZATION, writer)).andExpect(status().isBadRequest());
        mvc.perform(post("/sample/validated").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"x\"}")
                .header(HttpHeaders.AUTHORIZATION, writer)).andExpect(status().isOk());
    }

    @Test
    void authorizationIsCheckedBeforePathVariableConversion() throws Exception {
        String writer = TestTokens.bearer(TestTokens.withPermissions(Permissions.PRODUCT_WRITE));
        String reader = TestTokens.bearer(TestTokens.withPermissions(Permissions.PRODUCT_READ));

        mvc.perform(get("/sample/items/not-a-uuid").header(HttpHeaders.AUTHORIZATION, writer))
                .andExpect(status().isForbidden());
        mvc.perform(get("/sample/items/not-a-uuid").header(HttpHeaders.AUTHORIZATION, reader))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/sample/items/" + UUID.randomUUID()).header(HttpHeaders.AUTHORIZATION, reader))
                .andExpect(status().isOk());
    }

    @Test
    void aRoleNameAloneGrantsNoPermission() throws Exception {
        String token = TestTokens.builder().roles(List.of("ADMIN")).build(); // rol var ama izin yok
        getWith("/sample/products", token).andExpect(status().isForbidden());
    }

    @Test
    void authenticatedOnlyEndpointAcceptsAnyValidToken() throws Exception {
        UUID store = UUID.randomUUID();
        getWith("/sample/me", TestTokens.builder().email("op@test.local").roles(List.of("STORE_OPERATOR"))
                .permissions(List.of("order:read")).storeId(store).build()).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("op@test.local")).andExpect(jsonPath("$.storeId").value(store.toString()))
                .andExpect(jsonPath("$.actor").value("op@test.local"));
        getWith("/sample/me", null).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ acik uclar

    @Test
    void healthEndpointsAreNotBlockedByAuthentication() throws Exception {
        // Bu ornek uygulamada actuator yok (404), ama 401 degil: yol kimlik dogrulamasindan muaf
        getWith("/actuator/health/readiness", null).andExpect(status().isNotFound());
        getWith("/actuator/health", null).andExpect(status().isNotFound());
    }

    @Test
    void unknownPathsRequireAuthenticationToo() throws Exception {
        getWith("/nothing/here", null).andExpect(status().isUnauthorized());
    }

    @Test
    void apiDocsAreProtectedByDefault() throws Exception {
        getWith("/v3/api-docs", null).andExpect(status().isUnauthorized());
        getWith("/swagger-ui/index.html", null).andExpect(status().isUnauthorized());
    }

    @Test
    void anOptionsRequestWithoutATokenDoesNotBypassAuthorization() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options("/sample/products"))
                .andExpect(status().is4xxClientError());
    }
}
