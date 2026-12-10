package com.smartlogistics.identity.infrastructure;

import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.testing.RestContract;
import com.smartlogistics.security.testing.TestTokens;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Identity'nin kendi uclarinin yetkilendirmesi: GERCEK login ile alinmis token'larla uctan uca. */
@ExtendWith(OutputCaptureExtension.class)
class IdentitySecurityIntegrationTest extends AbstractIntegrationTest {

    private static final String NO_TOKEN = "";

    @Autowired ApplicationContext context;

    @Test
    void restAndPermissionContractIsStable() throws Exception {
        RestContract.verify(context);
    }

    private String tokenFor(String roles) throws Exception {
        String email = uniqueEmail("sec");
        String store = roles.contains("STORE_OPERATOR") ? ",\"storeId\":\"" + UUID.randomUUID() + "\"" : "";
        postJson("/api/v1/users", "{\"email\":\"" + email + "\",\"displayName\":\"T\",\"password\":\"" + STRONG
                + "\",\"roles\":" + roles + store + "}").andExpect(status().isCreated());
        return field(login(email, STRONG), "$.accessToken");
    }

    @Test
    void adminEndpointsRequireAuthenticationAndTheUserManagePermission() throws Exception {
        String managerToken = tokenFor("[\"LOGISTICS_MANAGER\"]");
        String storeToken = tokenFor("[\"STORE_OPERATOR\"]");
        UUID id = UUID.randomUUID();
        // MockMvc builder'lari degisebilirdir (header() ekler, ezmez): her kullanimda yeniden uretilir.
        List<java.util.function.Supplier<org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder>> requests = List.of(
                () -> get("/api/v1/users"), () -> get("/api/v1/users/" + id), () -> get("/api/v1/roles"),
                () -> post("/api/v1/users").contentType(MediaType.APPLICATION_JSON).content("{}"),
                () -> put("/api/v1/users/" + id + "/roles").contentType(MediaType.APPLICATION_JSON).content("{}"),
                () -> post("/api/v1/users/" + id + "/deactivate"), () -> post("/api/v1/users/" + id + "/activate"),
                () -> post("/api/v1/users/" + id + "/password").contentType(MediaType.APPLICATION_JSON).content("{}"));

        for (var request : requests) {
            mvc.perform(request.get().header("Authorization", NO_TOKEN)).andExpect(status().isUnauthorized());
            mvc.perform(request.get().header("Authorization", "Bearer " + managerToken)).andExpect(status().isForbidden());
            mvc.perform(request.get().header("Authorization", "Bearer " + storeToken)).andExpect(status().isForbidden());
        }
    }

    @Test
    void anAdminTokenObtainedByLoggingInReallyWorksOnAdminEndpoints() throws Exception {
        String adminToken = field(login(ADMIN_EMAIL, ADMIN_PASSWORD), "$.accessToken");

        mvc.perform(get("/api/v1/users").header("Authorization", "Bearer " + adminToken)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/roles").header("Authorization", "Bearer " + adminToken)).andExpect(status().isOk());
    }

    @Test
    void accountEndpointsNeedAnyValidTokenButNotAPermission() throws Exception {
        String viewerToken = tokenFor("[\"REPORT_VIEWER\"]");

        mvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + viewerToken)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/auth/me").header("Authorization", NO_TOKEN)).andExpect(status().isUnauthorized());
        postJson("/api/v1/auth/password", "{\"currentPassword\":\"x\",\"newPassword\":\"y\"}", null)
                .andExpect(status().isUnauthorized());
    }

    @Test
    void onlyLoginRefreshAndLogoutArePublic() throws Exception {
        // kimliksiz erisilebilen yollar: bos govdeyle 400 (dogrulama), 401 DEGIL
        postJson("/api/v1/auth/login", "{}", null).andExpect(status().isBadRequest());
        postJson("/api/v1/auth/refresh", "{}", null).andExpect(status().isBadRequest());
        postJson("/api/v1/auth/logout", "{}", null).andExpect(status().isBadRequest());
        // baska hicbir yol acik degil
        for (String path : List.of("/api/v1/users", "/api/v1/roles", "/api/v1/auth/me", "/api/v1/anything-else")) {
            mvc.perform(get(path).header("Authorization", NO_TOKEN)).andExpect(status().isUnauthorized());
        }
        mvc.perform(delete("/api/v1/users/" + UUID.randomUUID()).header("Authorization", NO_TOKEN))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aTokenForAUserThatNoLongerExistsCannotReadAProfile() throws Exception {
        String token = TestTokens.builder().subject(UUID.randomUUID().toString())
                .permissions(List.of(Permissions.ORDER_READ)).build();

        mvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + token)).andExpect(status().isNotFound());
    }

    @Test
    void passwordsAndTokensNeverAppearInTheLogs(CapturedOutput output) throws Exception {
        String email = uniqueEmail("log");
        createUser(email, "[\"REPORT_VIEWER\"]");
        String body = login(email, STRONG);
        loginStatus(email, "Wrong-Password-Secret-1");
        postJson("/api/v1/auth/refresh", "{\"refreshToken\":\"" + field(body, "$.refreshToken") + "\"}", null);
        postJson("/api/v1/auth/refresh", "{\"refreshToken\":\"" + field(body, "$.refreshToken") + "\"}", null); // reuse

        // Yalnizca uygulamanin log satirlari (MockMvc'nin test dokumleri degil)
        String appLog = output.getAll().lines().filter(l -> l.contains("[identity-service,"))
                .collect(java.util.stream.Collectors.joining("\n"));
        assertThat(appLog).doesNotContain(STRONG).doesNotContain("Wrong-Password-Secret-1")
                .doesNotContain(field(body, "$.accessToken")).doesNotContain(field(body, "$.refreshToken"))
                .doesNotContain(ADMIN_PASSWORD).doesNotContain("{bcrypt}");
        assertThat(appLog).as("security events are logged").contains("Login failed").contains("reuse detected");
    }
}
