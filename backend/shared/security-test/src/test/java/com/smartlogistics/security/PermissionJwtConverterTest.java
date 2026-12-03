package com.smartlogistics.security;

import com.smartlogistics.security.testing.TestKeys;
import com.smartlogistics.security.testing.TestTokens;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PermissionJwtConverterTest {

    private final JwtDecoder decoder = JwtValidation.decoder(TestKeys.PUBLIC, TestTokens.ISSUER, TestTokens.AUDIENCE);
    private final PermissionJwtConverter converter = new PermissionJwtConverter();

    @Test
    void mapsPermissionsAndRolesToAuthorities() {
        Jwt jwt = decoder.decode(TestTokens.builder().roles(List.of("LOGISTICS_MANAGER"))
                .permissions(List.of("order:read", "order:create")).build());

        var auth = converter.convert(jwt);

        assertThat(auth.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("order:read", "order:create", "ROLE_LOGISTICS_MANAGER");
        assertThat(auth.getName()).isEqualTo(jwt.getSubject());
    }

    @Test
    void missingOrMalformedClaimsGiveNoAuthorities() {
        Jwt noClaims = decoder.decode(TestTokens.builder().build());
        Jwt malformed = Jwt.withTokenValue("t").header("alg", "RS256").subject("u")
                .claim("permissions", "order:read").claim("roles", Map.of("a", "b")).build();

        assertThat(converter.convert(noClaims).getAuthorities()).isEmpty();
        assertThat(converter.convert(malformed).getAuthorities())
                .as("a string/object where a list is expected must not grant anything").isEmpty();
    }

    @Test
    void ignoresBlankAndNonStringEntries() {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "RS256").subject("u")
                .claim("permissions", List.of("order:read", "", 42, " ")).build();

        assertThat(converter.convert(jwt).getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactly("order:read");
    }

    @Test
    void buildsTheAuthenticatedUserIncludingStoreScope() {
        UUID store = UUID.randomUUID();
        Jwt jwt = decoder.decode(TestTokens.builder().email("op@store.test").roles(List.of("STORE_OPERATOR"))
                .permissions(List.of("order:read")).storeId(store).build());

        AuthenticatedUser user = CurrentUser.from(jwt);

        assertThat(user.email()).isEqualTo("op@store.test");
        assertThat(user.actor()).isEqualTo("op@store.test");
        assertThat(user.storeId()).isEqualTo(store);
        assertThat(user.isStoreScoped()).isTrue();
        assertThat(user.roles()).containsExactly("STORE_OPERATOR");
    }

    @Test
    void anInvalidStoreClaimBecomesTheMostRestrictiveScopeNotNoScope() {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "RS256").subject("u").claim("storeId", "not-a-uuid").build();

        AuthenticatedUser user = CurrentUser.from(jwt);

        assertThat(user.isStoreScoped()).as("a garbled scope must never widen access").isTrue();
        assertThat(user.storeId()).isEqualTo(new UUID(0, 0));
    }

    @Test
    void actorFallsBackToTheSubjectWhenThereIsNoEmail() {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "RS256").subject("abc-123").build();

        assertThat(CurrentUser.from(jwt).actor()).isEqualTo("user:abc-123");
    }

    @Test
    void permissionCatalogHasNoDuplicatesAndFollowsTheNamingConvention() {
        assertThat(Permissions.all()).doesNotHaveDuplicates().allMatch(p -> p.matches("[a-z]+:[a-z]+"));
        assertThat(Roles.all()).containsExactly("ADMIN", "LOGISTICS_MANAGER", "WAREHOUSE_OPERATOR", "STORE_OPERATOR",
                "REPORT_VIEWER");
    }
}
