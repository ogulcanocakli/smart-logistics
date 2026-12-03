package com.smartlogistics.identity.infrastructure;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RefreshTokenIntegrationTest extends AbstractIntegrationTest {

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    private int refreshStatus(String refreshToken) throws Exception {
        return postJson("/api/v1/auth/refresh", "{\"refreshToken\":\"" + refreshToken + "\"}", null).andReturn()
                .getResponse().getStatus();
    }

    private String refresh(String refreshToken) throws Exception {
        return postJson("/api/v1/auth/refresh", "{\"refreshToken\":\"" + refreshToken + "\"}", null).andReturn()
                .getResponse().getContentAsString();
    }

    @Test
    void refreshRotatesTheTokenAndIssuesAFreshAccessToken() throws Exception {
        String email = uniqueEmail("rot");
        String userId = createUser(email, "[\"WAREHOUSE_OPERATOR\"]");
        String first = login(email, STRONG);
        String firstRefresh = field(first, "$.refreshToken");

        String second = refresh(firstRefresh);

        assertThat(field(second, "$.refreshToken")).isNotEqualTo(firstRefresh);
        assertThat(field(second, "$.accessToken")).isNotEqualTo(field(first, "$.accessToken"));
        assertThat(activeRefreshTokens(userId)).as("only the newest token is active").isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(DISTINCT family_id) FROM refresh_tokens WHERE user_id = CAST(:u AS uuid)")
                .param("u", userId).query(Long.class).single()).as("same family across rotations").isEqualTo(1);
    }

    @Test
    void reusingARotatedTokenRevokesTheWholeSessionFamily() throws Exception {
        String email = uniqueEmail("reuse");
        String userId = createUser(email, "[\"WAREHOUSE_OPERATOR\"]");
        String oldRefresh = field(login(email, STRONG), "$.refreshToken");
        String newRefresh = field(refresh(oldRefresh), "$.refreshToken");

        // Eski (iptal edilmis) token tekrar sunuldu: calinmis olabilir.
        assertThat(refreshStatus(oldRefresh)).isEqualTo(401);

        assertThat(refreshStatus(newRefresh)).as("the legitimate newest token is revoked too").isEqualTo(401);
        assertThat(activeRefreshTokens(userId)).isZero();
        assertThat(jdbc.sql("SELECT revoked_reason FROM refresh_tokens WHERE user_id = CAST(:u AS uuid) "
                + "AND revoked_reason = 'REUSE_DETECTED' LIMIT 1").param("u", userId).query(String.class).optional())
                .isPresent();
    }

    @Test
    void aFreshLoginAfterReuseDetectionStartsAHealthySession() throws Exception {
        String email = uniqueEmail("relogin");
        createUser(email, "[\"REPORT_VIEWER\"]");
        String old = field(login(email, STRONG), "$.refreshToken");
        refresh(old);
        refreshStatus(old); // reuse -> family revoked

        String again = login(email, STRONG);

        assertThat(refreshStatus(field(again, "$.refreshToken"))).isEqualTo(200);
    }

    @Test
    void concurrentRefreshesWithTheSameTokenYieldExactlyOneSuccess() throws Exception {
        String email = uniqueEmail("race");
        String userId = createUser(email, "[\"REPORT_VIEWER\"]");
        String refreshToken = field(login(email, STRONG), "$.refreshToken");

        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            tasks.add(() -> refreshStatus(refreshToken));
        }
        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> f : pool.invokeAll(tasks)) {
            statuses.add(f.get(30, TimeUnit.SECONDS));
        }
        pool.shutdownNow();

        assertThat(statuses.stream().filter(s -> s == 200).count()).as("exactly one rotation wins").isEqualTo(1);
        assertThat(statuses.stream().filter(s -> s == 401).count()).isEqualTo(7);
        // Kayiplar yeniden kullanim sayilir: ailenin tamami (kazananin yeni token'i dahil) iptal edilir (siki politika).
        assertThat(activeRefreshTokens(userId)).isZero();
    }

    @Test
    void expiredAndUnknownRefreshTokensAreRejected() throws Exception {
        String email = uniqueEmail("exp");
        createUser(email, "[\"REPORT_VIEWER\"]");
        String refreshToken = field(login(email, STRONG), "$.refreshToken");

        assertThat(refreshStatus("unknown-" + "x".repeat(40))).isEqualTo(401);
        clock.advance(Duration.ofDays(8));
        assertThat(refreshStatus(refreshToken)).isEqualTo(401);
    }

    @Test
    void deactivatedUsersCannotRefreshAndTheirSessionsAreRevoked() throws Exception {
        String email = uniqueEmail("deact");
        String userId = createUser(email, "[\"REPORT_VIEWER\"]");
        String refreshToken = field(login(email, STRONG), "$.refreshToken");

        postJson("/api/v1/users/" + userId + "/deactivate", "{}").andExpect(status().isOk());

        assertThat(refreshStatus(refreshToken)).isEqualTo(401);
        assertThat(activeRefreshTokens(userId)).isZero();
        assertThat(loginStatus(email, STRONG)).isEqualTo(401);
    }

    @Test
    void roleChangesRevokeSessionsAndTheNewPermissionsAppearAfterRelogin() throws Exception {
        String email = uniqueEmail("roles");
        String userId = createUser(email, "[\"LOGISTICS_MANAGER\"]");
        String body = login(email, STRONG);
        assertThat(com.jayway.jsonpath.JsonPath.<List<String>>read(body, "$.user.permissions")).contains("order:cancel");

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/api/v1/users/" + userId + "/roles").contentType(MediaType.APPLICATION_JSON)
                .content("{\"roles\":[\"REPORT_VIEWER\"]}")).andExpect(status().isOk());

        assertThat(refreshStatus(field(body, "$.refreshToken"))).as("old sessions are closed").isEqualTo(401);
        String relogin = login(email, STRONG);
        assertThat(com.jayway.jsonpath.JsonPath.<List<String>>read(relogin, "$.user.permissions"))
                .doesNotContain("order:cancel").contains("report:read");
    }

    @Test
    void logoutRevokesTheSessionAndIsIdempotent() throws Exception {
        String email = uniqueEmail("out");
        String userId = createUser(email, "[\"REPORT_VIEWER\"]");
        String refreshToken = field(login(email, STRONG), "$.refreshToken");

        postJson("/api/v1/auth/logout", "{\"refreshToken\":\"" + refreshToken + "\"}", null).andExpect(status().isNoContent());
        postJson("/api/v1/auth/logout", "{\"refreshToken\":\"" + refreshToken + "\"}", null).andExpect(status().isNoContent());
        postJson("/api/v1/auth/logout", "{\"refreshToken\":\"never-issued-token-value\"}", null)
                .andExpect(status().isNoContent());

        assertThat(refreshStatus(refreshToken)).isEqualTo(401);
        assertThat(activeRefreshTokens(userId)).isZero();
    }

    @Test
    void changingThePasswordClosesEverySessionAndReplacesTheCredentials() throws Exception {
        String email = uniqueEmail("pwd");
        String userId = createUser(email, "[\"REPORT_VIEWER\"]");
        String body = login(email, STRONG);
        String token = field(body, "$.accessToken");
        String refreshToken = field(body, "$.refreshToken");
        String newPassword = "N3w-Transport-Pass-77";

        postJson("/api/v1/auth/password", "{\"currentPassword\":\"" + STRONG + "\",\"newPassword\":\"" + newPassword + "\"}",
                token).andExpect(status().isNoContent());

        assertThat(refreshStatus(refreshToken)).isEqualTo(401);
        assertThat(activeRefreshTokens(userId)).isZero();
        assertThat(loginStatus(email, STRONG)).as("old password no longer works").isEqualTo(401);
        assertThat(loginStatus(email, newPassword)).isEqualTo(200);
    }

    @Test
    void changingThePasswordRequiresTheCurrentOneAndAStrongNewOne() throws Exception {
        String email = uniqueEmail("pwd2");
        createUser(email, "[\"REPORT_VIEWER\"]");
        String token = field(login(email, STRONG), "$.accessToken");

        postJson("/api/v1/auth/password", "{\"currentPassword\":\"Wrong-Current-123\",\"newPassword\":\"N3w-Transport-Pass-77\"}",
                token).andExpect(status().isBadRequest());
        postJson("/api/v1/auth/password", "{\"currentPassword\":\"" + STRONG + "\",\"newPassword\":\"short1\"}", token)
                .andExpect(status().isBadRequest())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.violations").isNotEmpty());
        postJson("/api/v1/auth/password", "{\"currentPassword\":\"" + STRONG + "\",\"newPassword\":\"" + STRONG + "\"}",
                token).andExpect(status().isBadRequest());
        assertThat(loginStatus(email, STRONG)).as("nothing changed").isEqualTo(200);
    }

    @Test
    void wrongCurrentPasswordGuessesCountTowardsTheLockout() throws Exception {
        String email = uniqueEmail("guess");
        createUser(email, "[\"REPORT_VIEWER\"]");
        String token = field(login(email, STRONG), "$.accessToken");

        for (int i = 0; i < 5; i++) {
            postJson("/api/v1/auth/password", "{\"currentPassword\":\"Wrong-Current-12" + i
                    + "\",\"newPassword\":\"N3w-Transport-Pass-77\"}", token).andExpect(status().isBadRequest());
        }

        assertThat(loginStatus(email, STRONG)).as("a stolen access token must not allow guessing the password")
                .isEqualTo(401);
        mvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + token)).andReturn();
    }
}
