package com.smartlogistics.identity.infrastructure;

import com.jayway.jsonpath.JsonPath;
import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.Roles;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class UserManagementIntegrationTest extends AbstractIntegrationTest {

    private String create(String email, String roles, String storeId) throws Exception {
        return "{\"email\":\"" + email + "\",\"displayName\":\"Test\",\"password\":\"" + STRONG + "\",\"roles\":" + roles
                + (storeId == null ? "" : ",\"storeId\":\"" + storeId + "\"") + "}";
    }

    @Test
    void createdUsersAreStoredWithAHashedPasswordAndNeverReturnSecrets() throws Exception {
        String email = uniqueEmail("new");

        var result = postJson("/api/v1/users", create(email, "[\"LOGISTICS_MANAGER\"]", null)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email)).andExpect(jsonPath("$.roles[0]").value("LOGISTICS_MANAGER"))
                .andExpect(jsonPath("$.active").value(true)).andExpect(jsonPath("$.locked").value(false))
                .andExpect(content().string(not(containsString("password"))))
                .andExpect(content().string(not(containsString("bcrypt")))).andReturn();

        String id = JsonPath.read(result.getResponse().getContentAsString(), "$.id");
        assertThat(jdbc.sql("SELECT password_hash FROM users WHERE id = CAST(:i AS uuid)").param("i", id)
                .query(String.class).single()).startsWith("{bcrypt}").doesNotContain(STRONG);
        mvc.perform(get("/api/v1/users/" + id)).andExpect(status().isOk())
                .andExpect(content().string(not(containsString("passwordHash"))));
    }

    @Test
    void emailsAreUniqueCaseInsensitivelyAndValidated() throws Exception {
        String email = uniqueEmail("dup");
        postJson("/api/v1/users", create(email, "[\"REPORT_VIEWER\"]", null)).andExpect(status().isCreated());

        postJson("/api/v1/users", create(email.toUpperCase(), "[\"REPORT_VIEWER\"]", null)).andExpect(status().isConflict());
        postJson("/api/v1/users", create("not-an-email", "[\"REPORT_VIEWER\"]", null)).andExpect(status().isBadRequest());
        postJson("/api/v1/users", create("a@b", "[\"REPORT_VIEWER\"]", null)).andExpect(status().isBadRequest());
    }

    @Test
    void weakPasswordsAreRejectedWithoutEchoingThem() throws Exception {
        postJson("/api/v1/users", "{\"email\":\"" + uniqueEmail("weak") + "\",\"displayName\":\"T\",\"password\":\"password1234\","
                + "\"roles\":[\"REPORT_VIEWER\"]}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Weak password")).andExpect(jsonPath("$.violations").isNotEmpty())
                .andExpect(content().string(not(containsString("password1234"))));
    }

    @Test
    void roleAndStoreAssignmentRulesAreEnforced() throws Exception {
        String store = UUID.randomUUID().toString();

        postJson("/api/v1/users", create(uniqueEmail("r1"), "[\"NO_SUCH_ROLE\"]", null)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("NO_SUCH_ROLE")));
        postJson("/api/v1/users", create(uniqueEmail("r2"), "[\"admin\"]", null)).andExpect(status().isBadRequest());
        postJson("/api/v1/users", create(uniqueEmail("r3"), "[]", null)).andExpect(status().isBadRequest());
        postJson("/api/v1/users", create(uniqueEmail("r4"), "[\"STORE_OPERATOR\"]", null)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("storeId")));
        postJson("/api/v1/users", create(uniqueEmail("r5"), "[\"STORE_OPERATOR\",\"ADMIN\"]", store))
                .andExpect(status().isBadRequest());
        postJson("/api/v1/users", create(uniqueEmail("r6"), "[\"ADMIN\"]", store)).andExpect(status().isBadRequest());
        postJson("/api/v1/users", create(uniqueEmail("r7"), "[\"STORE_OPERATOR\"]", store)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.storeId").value(store));
    }

    @Test
    void storeOperatorTokensCarryTheStoreScope() throws Exception {
        UUID store = UUID.randomUUID();
        String email = uniqueEmail("store");
        postJson("/api/v1/users", create(email, "[\"STORE_OPERATOR\"]", store.toString())).andExpect(status().isCreated());

        String body = login(email, STRONG);

        assertThat(field(body, "$.user.storeId")).isEqualTo(store.toString());
        String payload = new String(java.util.Base64.getUrlDecoder().decode(field(body, "$.accessToken").split("\\.")[1]));
        assertThat(payload).contains("\"storeId\":\"" + store + "\"");
    }

    @Test
    void usersCanBeListedFilteredAndFetched() throws Exception {
        String email = uniqueEmail("list");
        String id = createUser(email, "[\"WAREHOUSE_OPERATOR\"]");

        mvc.perform(get("/api/v1/users").param("role", "WAREHOUSE_OPERATOR").param("active", "true").param("size", "200"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[*].email", hasItem(email)));
        mvc.perform(get("/api/v1/users").param("role", "NO_SUCH")).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/v1/users")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/users").param("size", "0")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/users/" + id)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/users/" + UUID.randomUUID())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/users/not-a-uuid")).andExpect(status().isBadRequest());
    }

    @Test
    void lastActiveAdminIsProtectedAndYouCannotDeactivateYourself() throws Exception {
        // Aktif tum yoneticileri (biri hariç) gecici olarak pasiflestirip sonunda geri acariz.
        List<String> admins = jdbc.sql("SELECT CAST(u.id AS text) FROM users u JOIN user_roles ur ON ur.user_id = u.id "
                + "WHERE ur.role_name = 'ADMIN' AND u.active").query(String.class).list();
        String keeper = createUser(uniqueEmail("keeper"), "[\"ADMIN\"]");
        List<String> others = new java.util.ArrayList<>(admins);
        try {
            for (String id : others) {
                jdbc.sql("UPDATE users SET active = false WHERE id = CAST(:i AS uuid)").param("i", id).update();
            }
            // yalnizca 'keeper' aktif yonetici
            postJson("/api/v1/users/" + keeper + "/deactivate", "{}").andExpect(status().isConflict())
                    .andExpect(jsonPath("$.detail").value(containsString("last active administrator")));
            mvc.perform(put("/api/v1/users/" + keeper + "/roles").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"roles\":[\"REPORT_VIEWER\"]}")).andExpect(status().isConflict());
            assertThat(jdbc.sql("SELECT active FROM users WHERE id = CAST(:i AS uuid)").param("i", keeper)
                    .query(Boolean.class).single()).isTrue();
        } finally {
            for (String id : others) {
                jdbc.sql("UPDATE users SET active = true WHERE id = CAST(:i AS uuid)").param("i", id).update();
            }
        }
    }

    @Test
    void anAdministratorCannotDeactivateTheirOwnAccount() throws Exception {
        String email = uniqueEmail("self");
        String selfId = createUser(email, "[\"ADMIN\"]");
        String token = field(login(email, STRONG), "$.accessToken");

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/v1/users/" + selfId + "/deactivate").header("Authorization", "Bearer " + token))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value(containsString("your own account")));
    }

    @Test
    void activatingAUserUnlocksTheAccountAndAdminResetClosesSessions() throws Exception {
        String email = uniqueEmail("unlock");
        String id = createUser(email, "[\"REPORT_VIEWER\"]");
        String refresh = field(login(email, STRONG), "$.refreshToken");
        for (int i = 0; i < 5; i++) {
            loginStatus(email, "Wrong-Password-1" + i);
        }
        assertThat(loginStatus(email, STRONG)).isEqualTo(401);

        postJson("/api/v1/users/" + id + "/password", "{\"newPassword\":\"Adm1n-Reset-Pass-88\"}").andExpect(status().isNoContent());

        assertThat(loginStatus(email, "Adm1n-Reset-Pass-88")).as("reset unlocks the account").isEqualTo(200);
        assertThat(jdbc.sql("SELECT count(*) FROM refresh_tokens WHERE token_hash <> '' AND revoked_reason = 'PASSWORD_RESET' "
                + "AND user_id = CAST(:u AS uuid)").param("u", id).query(Long.class).single()).isPositive();
        postJson("/api/v1/users/" + id + "/password", "{\"newPassword\":\"weak\"}").andExpect(status().isBadRequest());
        postJson("/api/v1/users/" + id + "/deactivate", "{}").andExpect(status().isOk());
        postJson("/api/v1/users/" + id + "/activate", "{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));
    }

    // ------------------------------------------------------------------ rol / izin katalogu

    @Test
    void rolesEndpointListsTheFixedCatalogWithTheirPermissions() throws Exception {
        mvc.perform(get("/api/v1/roles")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(5)))
                .andExpect(jsonPath("$[?(@.name == 'ADMIN')].permissions[0]").exists());
    }

    @Test
    void databaseCatalogMatchesTheCodeCatalog() {
        Set<String> dbPermissions = Set.copyOf(jdbc.sql("SELECT name FROM permissions").query(String.class).list());
        Set<String> dbRoles = Set.copyOf(jdbc.sql("SELECT name FROM roles").query(String.class).list());

        assertThat(dbPermissions).as("every endpoint permission must exist in the seed, and nothing else")
                .containsExactlyInAnyOrderElementsOf(Permissions.all());
        assertThat(dbRoles).containsExactlyInAnyOrderElementsOf(Roles.all());
    }

    @Test
    void theRolePermissionMatrixGrantsLeastPrivilege() {
        Set<String> admin = permissionsOf(Roles.ADMIN);
        Set<String> manager = permissionsOf(Roles.LOGISTICS_MANAGER);
        Set<String> warehouse = permissionsOf(Roles.WAREHOUSE_OPERATOR);
        Set<String> store = permissionsOf(Roles.STORE_OPERATOR);
        Set<String> viewer = permissionsOf(Roles.REPORT_VIEWER);

        assertThat(admin).containsExactlyInAnyOrderElementsOf(Permissions.all());
        // yalnizca ADMIN kullanici yonetir
        assertThat(List.of(manager, warehouse, store, viewer)).allSatisfy(p -> assertThat(p).doesNotContain(Permissions.USER_MANAGE));
        // stok duzeltmesi: yetkisiz roller yapamaz (blueprint test #8)
        assertThat(store).doesNotContain(Permissions.INVENTORY_ADJUST, Permissions.INVENTORY_RESERVE);
        assertThat(viewer).doesNotContain(Permissions.INVENTORY_ADJUST);
        assertThat(warehouse).contains(Permissions.INVENTORY_ADJUST, Permissions.ORDER_PREPARE, Permissions.SHIPMENT_DISPATCH);
        // magaza operatoru siparis olusturur/iptal eder, urun/depo/magaza yazamaz, sevk edemez
        assertThat(store).contains(Permissions.ORDER_CREATE, Permissions.ORDER_CANCEL, Permissions.SHIPMENT_DELIVER)
                .doesNotContain(Permissions.PRODUCT_WRITE, Permissions.WAREHOUSE_WRITE, Permissions.STORE_WRITE,
                        Permissions.SHIPMENT_DISPATCH, Permissions.ORDER_PREPARE);
        // arama: herkes okur (magaza operatoru icin sonuclar kendi magazasina daralir); indeks yeniden olusturma yalnizca ADMIN
        assertThat(List.of(manager, warehouse, store, viewer)).allSatisfy(p -> assertThat(p).contains(Permissions.SEARCH_READ)
                .doesNotContain(Permissions.SEARCH_ADMIN, Permissions.REPORT_ADMIN));
        // raporlar: magaza ve depo operatorleri toplu raporlari gormez
        assertThat(List.of(warehouse, store)).allSatisfy(p -> assertThat(p).doesNotContain(Permissions.REPORT_READ));
        assertThat(List.of(manager, viewer)).allSatisfy(p -> assertThat(p).contains(Permissions.REPORT_READ));
        // rapor goruntuleyici: yalnizca okuma
        assertThat(viewer).allSatisfy(p -> assertThat(p).matches(".*:(read|inbox)"));
    }

    private Set<String> permissionsOf(String role) {
        return Set.copyOf(jdbc.sql("SELECT permission_name FROM role_permissions WHERE role_name = :r").param("r", role)
                .query(String.class).list());
    }
}
