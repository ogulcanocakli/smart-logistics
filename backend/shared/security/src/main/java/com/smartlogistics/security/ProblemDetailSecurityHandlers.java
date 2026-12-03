package com.smartlogistics.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** 401/403 yanitlari RFC 9457 Problem Details bicimindedir; dogrulama hatasinin ayrintisi istemciye sizdirilmaz. */
public final class ProblemDetailSecurityHandlers {

    private static final Logger log = LoggerFactory.getLogger(ProblemDetailSecurityHandlers.class);

    private ProblemDetailSecurityHandlers() {
    }

    public static AuthenticationEntryPoint entryPoint() {
        return (HttpServletRequest request, HttpServletResponse response, AuthenticationException ex) -> {
            log.debug("Unauthorized request to {}: {}", request.getRequestURI(), ex.getMessage());
            response.setHeader("WWW-Authenticate", "Bearer");
            write(response, HttpStatus.UNAUTHORIZED, "Unauthorized", "Authentication is required or the token is invalid.");
        };
    }

    public static AccessDeniedHandler accessDeniedHandler() {
        return (HttpServletRequest request, HttpServletResponse response, AccessDeniedException ex) -> {
            log.info("Access denied to {} {}", request.getMethod(), request.getRequestURI());
            write(response, HttpStatus.FORBIDDEN, "Forbidden", "You do not have permission to perform this action.");
        };
    }

    private static void write(HttpServletResponse response, HttpStatus status, String title, String detail)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"" + title + "\",\"status\":" + status.value()
                + ",\"detail\":\"" + detail + "\"}");
    }
}
