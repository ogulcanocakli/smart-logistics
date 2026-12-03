package com.smartlogistics.gateway.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;

/**
 * Auth uclari (login/refresh/logout) icin hiz sinirlama anahtari: istemci IP'si.
 *
 * <p>Gateway kenar servistir; X-Forwarded-For gibi istemci kontrollu basliklara GUVENILMEZ (sahte baslikla sinir
 * asilabilirdi). Gateway bir ters vekilin arkasina alinirsa vekilin IP'si degil gercek IP'nin kullanilmasi icin
 * ForwardedHeaderTransformer yalnizca guvenilen vekil varsa etkinlestirilmelidir (bkz. runbook).
 */
@Configuration
public class RateLimitConfiguration {

    @Bean
    KeyResolver ipKeyResolver() {
        return exchange -> {
            InetSocketAddress address = exchange.getRequest().getRemoteAddress();
            String key = address == null || address.getAddress() == null ? "unknown"
                    : address.getAddress().getHostAddress();
            return Mono.just(key);
        };
    }
}
