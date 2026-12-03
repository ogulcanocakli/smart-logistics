package com.smartlogistics.security;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Yetki hatalarini (403/401) servislerin genel hata yakalayicilarindan (ExceptionHandler(Exception.class)) KORUR.
 *
 * <p>@PreAuthorize reddi, controller cagrisi icinde AccessDeniedException olarak firlar; serviste bir catch-all handler
 * varsa onu 500'e cevirir. Bu advice en yuksek onceliktedir ve istisnayi yeniden firlatir; boylece Spring Security'nin
 * ExceptionTranslationFilter'i istisnayi dogru Problem Details yanitina (403/401) cevirir.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SecurityExceptionPassThroughAdvice {

    @ExceptionHandler({AccessDeniedException.class, AuthenticationException.class})
    void passThrough(RuntimeException ex) {
        throw ex;
    }
}
