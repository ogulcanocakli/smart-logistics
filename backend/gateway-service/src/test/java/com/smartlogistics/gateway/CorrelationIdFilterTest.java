package com.smartlogistics.gateway;

import com.smartlogistics.gateway.filter.CorrelationIdFilter;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class CorrelationIdFilterTest {

    private final CorrelationIdFilter filter = new CorrelationIdFilter();

    private String run(MockServerHttpRequest.BaseBuilder<?> request, AtomicReference<String> forwarded) {
        MockServerWebExchange exchange = MockServerWebExchange.from(request);
        filter.filter(exchange, (ServerWebExchange ex) -> {
            forwarded.set(ex.getRequest().getHeaders().getFirst(CorrelationIdFilter.HEADER));
            return Mono.empty();
        }).block();
        return exchange.getResponse().getHeaders().getFirst(CorrelationIdFilter.HEADER);
    }

    @Test
    void generatesIdWhenMissing() {
        AtomicReference<String> forwarded = new AtomicReference<>();

        String responseId = run(MockServerHttpRequest.get("/api/v1/products"), forwarded);

        assertThat(responseId).isNotBlank();
        assertThat(forwarded.get()).isEqualTo(responseId);
    }

    @Test
    void keepsSafeIncomingId() {
        AtomicReference<String> forwarded = new AtomicReference<>();

        String responseId = run(MockServerHttpRequest.get("/x").header(CorrelationIdFilter.HEADER, "corr-123"),
                forwarded);

        assertThat(responseId).isEqualTo("corr-123");
        assertThat(forwarded.get()).isEqualTo("corr-123");
    }

    @Test
    void replacesUnsafeIncomingId() {
        AtomicReference<String> forwarded = new AtomicReference<>();

        String responseId = run(MockServerHttpRequest.get("/x")
                .header(CorrelationIdFilter.HEADER, "bad id\nforged-log-line"), forwarded);

        assertThat(responseId).doesNotContain("\n").doesNotContain(" ");
        assertThat(forwarded.get()).isEqualTo(responseId);
    }
}
