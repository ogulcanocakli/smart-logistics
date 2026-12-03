package com.smartlogistics.security.testing;

import com.smartlogistics.security.JwtValidation;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Servis testleri icin guvenlik altyapisi (@Import ile eklenir):
 * <ul>
 *   <li>Gercek dogrulama kurallarini ({@link JwtValidation}) test anahtariyla kullanan JwtDecoder; boylece testler
 *       imza/sure/issuer/audience dogrulamasindan gercekten gecer (mock'lanmaz).</li>
 *   <li>Her MockMvc istegine varsayilan olarak tum izinlere sahip bir yonetici token'i ekler. Bir test kendi
 *       Authorization header'ini verirse o gecerli olur (varsayilan ezilir).</li>
 * </ul>
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestSecurityConfiguration {

    @Bean
    @Primary
    JwtDecoder testJwtDecoder() {
        return JwtValidation.decoder(TestKeys.PUBLIC, TestTokens.ISSUER, TestTokens.AUDIENCE);
    }

    @Bean
    MockMvcBuilderCustomizer defaultAdminTokenCustomizer() {
        return builder -> builder.defaultRequest(get("/")
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.admin())));
    }
}
