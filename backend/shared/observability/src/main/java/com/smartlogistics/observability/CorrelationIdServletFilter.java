package com.smartlogistics.observability;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/** Gateway'den gelen X-Correlation-Id'yi MDC'ye alir (yoksa uretir) ve yanita da yazar. */
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdServletFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String incoming = request.getHeader(CorrelationContext.HEADER);
        String correlationId = CorrelationContext.isValid(incoming) ? incoming : CorrelationContext.newId();
        response.setHeader(CorrelationContext.HEADER, correlationId);
        try (CorrelationContext.Scope ignored = CorrelationContext.open(correlationId, null)) {
            chain.doFilter(request, response);
        }
    }
}
