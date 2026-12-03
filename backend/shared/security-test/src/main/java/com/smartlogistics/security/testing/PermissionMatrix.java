package com.smartlogistics.security.testing;

import com.smartlogistics.security.Permissions;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.util.ArrayList;
import java.util.List;

/**
 * Bir servisin tum endpoint'leri icin izin matrisini dogrular. Her endpoint icin:
 * <ol>
 *   <li>kimliksiz istek -> 401</li>
 *   <li>GEREKLI IZIN HARIC tum izinlere sahip token -> 403 (yani baska hicbir izin gerekli izin yerine gecmez)</li>
 *   <li>yalnizca gerekli izne sahip token -> 401/403 DEGIL (is mantigi sonucu 200/201/400/404/409 olabilir)</li>
 * </ol>
 */
public final class PermissionMatrix {

    private PermissionMatrix() {
    }

    public record Endpoint(HttpMethod method, String path, String body, String permission) {

        public static Endpoint get(String path, String permission) {
            return new Endpoint(HttpMethod.GET, path, null, permission);
        }

        public static Endpoint post(String path, String body, String permission) {
            return new Endpoint(HttpMethod.POST, path, body, permission);
        }

        public static Endpoint put(String path, String body, String permission) {
            return new Endpoint(HttpMethod.PUT, path, body, permission);
        }

        public static Endpoint delete(String path, String permission) {
            return new Endpoint(HttpMethod.DELETE, path, null, permission);
        }

        @Override
        public String toString() {
            return method + " " + path + " [" + permission + "]";
        }
    }

    public static void verify(MockMvc mvc, List<Endpoint> endpoints) throws Exception {
        List<String> problems = new ArrayList<>();
        for (Endpoint endpoint : endpoints) {
            int anonymous = status(mvc, endpoint, "");
            if (anonymous != 401) {
                problems.add(endpoint + ": no token -> expected 401 but was " + anonymous);
            }
            List<String> others = Permissions.all().stream().filter(p -> !p.equals(endpoint.permission())).toList();
            int withoutPermission = status(mvc, endpoint,
                    TestTokens.bearer(TestTokens.builder().permissions(others).build()));
            if (withoutPermission != 403) {
                problems.add(endpoint + ": every permission except " + endpoint.permission()
                        + " -> expected 403 but was " + withoutPermission);
            }
            int withPermission = status(mvc, endpoint,
                    TestTokens.bearer(TestTokens.withPermissions(endpoint.permission())));
            if (withPermission == 401 || withPermission == 403) {
                problems.add(endpoint + ": with the required permission -> unexpectedly " + withPermission);
            }
        }
        if (!problems.isEmpty()) {
            throw new AssertionError("Permission matrix violations:\n  " + String.join("\n  ", problems));
        }
    }

    private static int status(MockMvc mvc, Endpoint e, String authorization) throws Exception {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(e.method(), e.path())
                .header(HttpHeaders.AUTHORIZATION, authorization);
        if (e.body() != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(e.body());
        }
        return mvc.perform(request).andReturn().getResponse().getStatus();
    }
}
