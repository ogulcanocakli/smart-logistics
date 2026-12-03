package com.smartlogistics.identity.infrastructure;

import com.jayway.jsonpath.JsonPath;
import com.smartlogistics.security.testing.TestKeys;
import com.smartlogistics.security.testing.TestSecurityConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Clock;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest(properties = {
        "identity.password.bcrypt-strength=4",
        "identity.bootstrap-admin.email=Admin@Test.Local",
        "identity.bootstrap-admin.password=Adm1n-Passw0rd-Test"})
@AutoConfigureMockMvc
@Import({TestSecurityConfiguration.class, AbstractIntegrationTest.TestIdentityConfiguration.class})
abstract class AbstractIntegrationTest {

    static final String ADMIN_EMAIL = "admin@test.local";
    static final String ADMIN_PASSWORD = "Adm1n-Passw0rd-Test";
    static final String STRONG = "Tr4nsport-Hub-2026";

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    static {
        POSTGRES.start();
    }

    /** Test anahtari PEM (PKCS#8) olarak gecici dosyaya yazilir: uretimdeki anahtar yukleyici kodu da calisir. */
    static final java.nio.file.Path SIGNING_KEY_FILE = writeSigningKey();

    private static java.nio.file.Path writeSigningKey() {
        try {
            String pem = "-----BEGIN PRIVATE KEY-----\n" + java.util.Base64.getMimeEncoder(64, new byte[] {'\n'})
                    .encodeToString(TestKeys.PRIVATE.getEncoded()) + "\n-----END PRIVATE KEY-----\n";
            java.nio.file.Path file = java.nio.file.Files.createTempFile("identity-test-key", ".pem");
            java.nio.file.Files.writeString(file, pem);
            file.toFile().deleteOnExit();
            return file;
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("identity.jwt.private-key-location", () -> "file:" + SIGNING_KEY_FILE);
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    /** Testler zamani ilerletebilir (kilit suresi, refresh token omru). */
    @TestConfiguration(proxyBeanMethods = false)
    static class TestIdentityConfiguration {

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock();
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired MutableClock clock;

    // ------------------------------------------------------------------ yardimcilar

    static String uniqueEmail(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
    }

    ResultActions postJson(String path, String json) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    /** Bu istek, varsayilan yonetici header'i yerine verilen (veya bos = kimliksiz) Authorization ile gider. */
    ResultActions postJson(String path, String json, String bearerOrNull) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json)
                .header(HttpHeaders.AUTHORIZATION, bearerOrNull == null ? "" : "Bearer " + bearerOrNull));
    }

    String login(String email, String password) throws Exception {
        return postJson("/api/v1/auth/login", "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}", null)
                .andReturn().getResponse().getContentAsString();
    }

    int loginStatus(String email, String password) throws Exception {
        return postJson("/api/v1/auth/login", "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}", null)
                .andReturn().getResponse().getStatus();
    }

    /** Yonetici API'siyle kullanici olusturur; kimligi doner. */
    String createUser(String email, String roles) throws Exception {
        MvcResult result = postJson("/api/v1/users", "{\"email\":\"" + email + "\",\"displayName\":\"Test User\","
                + "\"password\":\"" + STRONG + "\",\"roles\":" + roles + "}").andReturn();
        if (result.getResponse().getStatus() != 201) {
            throw new IllegalStateException("user creation failed: " + result.getResponse().getContentAsString());
        }
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    static String field(String json, String path) {
        return JsonPath.read(json, path);
    }

    long activeRefreshTokens(String userId) {
        return jdbc.sql("SELECT count(*) FROM refresh_tokens WHERE user_id = CAST(:u AS uuid) AND revoked_at IS NULL")
                .param("u", userId).query(Long.class).single();
    }

    Clock clock() {
        return clock;
    }
}
