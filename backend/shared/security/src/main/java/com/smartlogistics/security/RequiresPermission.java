package com.smartlogistics.security;

import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Endpoint'i bir izne baglar: {@code @RequiresPermission(Permissions.ORDER_READ)}. Sabit kullanimi yazim hatasini
 * derleme zamaninda yakalar; {@link ControllerSecurityAudit} bu (veya baska bir yetki) annotation'i olmayan
 * endpoint'i uygulama baslarken reddeder.
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@PreAuthorize("hasAuthority('{value}')")
public @interface RequiresPermission {

    String value();
}
