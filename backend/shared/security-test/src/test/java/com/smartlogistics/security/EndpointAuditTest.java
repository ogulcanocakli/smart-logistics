package com.smartlogistics.security;

import com.smartlogistics.security.sample.SampleController;
import com.smartlogistics.security.unprotectedsample.UnprotectedApp;
import com.smartlogistics.security.unprotectedsample.UnprotectedController;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.web.method.HandlerMethod;

import java.lang.reflect.Method;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** "Guvenli varsayilan": yetki annotation'i olmayan endpoint varsa uygulama baslamaz. */
class EndpointAuditTest {

    private static HandlerMethod handler(Object bean, String method) throws Exception {
        Method m = bean.getClass().getMethod(method);
        return new HandlerMethod(bean, m);
    }

    @Test
    void findsOnlyTheHandlersWithoutAnAuthorizationAnnotation() throws Exception {
        List<String> unprotected = ControllerSecurityAudit.findUnprotected(List.of(
                handler(new SampleController(), "read"), handler(new SampleController(), "me"),
                handler(new UnprotectedController(), "oops")));

        assertThat(unprotected).containsExactly("UnprotectedController#oops");
    }

    @Test
    void protectedControllersPassTheAudit() throws Exception {
        assertThat(ControllerSecurityAudit.findUnprotected(List.of(handler(new SampleController(), "read"),
                handler(new SampleController(), "write"), handler(new SampleController(), "me")))).isEmpty();
    }

    @Test
    void applicationFailsToStartWhenAnEndpointHasNoAuthorization() {
        assertThatThrownBy(() -> new SpringApplicationBuilder(UnprotectedApp.class)
                .properties("server.port=0", "spring.main.banner-mode=off").run())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("UnprotectedController#oops");
    }

    @Test
    void theAuditCanBeSwitchedOffExplicitly() {
        try (ConfigurableApplicationContext ctx = new SpringApplicationBuilder(UnprotectedApp.class)
                .properties("server.port=0", "spring.main.banner-mode=off",
                        "smartlogistics.security.audit-endpoints=false").run()) {
            assertThat(ctx.isRunning()).isTrue();
        }
    }
}
