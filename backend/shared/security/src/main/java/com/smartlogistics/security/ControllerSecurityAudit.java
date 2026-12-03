package com.smartlogistics.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationListener;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.access.annotation.Secured;
import org.springframework.security.access.prepost.PostAuthorize;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.Collection;
import java.util.List;

/**
 * "Guvenli varsayilan": yetki annotation'i ({@link RequiresPermission}, {@code @PreAuthorize}, ...) olmayan HER
 * endpoint uygulamanin baslamasini engeller. Kimlik dogrulama zaten her istek icin zorunludur; bu denetim, yeni
 * eklenen bir endpoint'in "giris yapmis herkese acik" kalmasini onler.
 */
public class ControllerSecurityAudit implements ApplicationListener<ContextRefreshedEvent> {

    private static final Logger log = LoggerFactory.getLogger(ControllerSecurityAudit.class);

    private volatile boolean done;

    @Override
    public void onApplicationEvent(ContextRefreshedEvent event) {
        if (done) {
            return;
        }
        done = true;
        List<String> unprotected = event.getApplicationContext().getBeansOfType(RequestMappingHandlerMapping.class)
                .values().stream().flatMap(m -> findUnprotected(m.getHandlerMethods().values()).stream()).toList();
        if (!unprotected.isEmpty()) {
            throw new IllegalStateException("Endpoints without an authorization annotation "
                    + "(@RequiresPermission / @PreAuthorize): " + unprotected);
        }
        log.info("Endpoint security audit passed");
    }

    /** Altyapi controller'lari (hata sayfasi, springdoc) haric, yetki annotation'i olmayan handler'lar. */
    public static List<String> findUnprotected(Collection<HandlerMethod> handlers) {
        return handlers.stream().filter(h -> !isInfrastructure(h) && !isProtected(h))
                .map(h -> h.getBeanType().getSimpleName() + "#" + h.getMethod().getName()).sorted().toList();
    }

    private static boolean isInfrastructure(HandlerMethod h) {
        String name = h.getBeanType().getName();
        return name.startsWith("org.springframework.") || name.startsWith("org.springdoc.")
                || name.startsWith("io.swagger.");
    }

    private static boolean isProtected(HandlerMethod h) {
        for (Class<? extends java.lang.annotation.Annotation> type : List.of(PreAuthorize.class, PostAuthorize.class,
                Secured.class)) {
            if (AnnotatedElementUtils.hasAnnotation(h.getMethod(), type)
                    || AnnotatedElementUtils.hasAnnotation(h.getBeanType(), type)) {
                return true;
            }
        }
        return false;
    }
}
