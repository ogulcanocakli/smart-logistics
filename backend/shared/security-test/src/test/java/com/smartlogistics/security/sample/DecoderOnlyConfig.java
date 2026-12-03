package com.smartlogistics.security.sample;

import com.smartlogistics.security.JwtValidation;
import com.smartlogistics.security.testing.TestKeys;
import com.smartlogistics.security.testing.TestTokens;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/** Yalnizca test anahtariyla dogrulayan decoder (varsayilan admin header'i EKLEMEZ: 401 senaryolari icin). */
@TestConfiguration(proxyBeanMethods = false)
public class DecoderOnlyConfig {

    @Bean
    @Primary
    JwtDecoder decoder() {
        return JwtValidation.decoder(TestKeys.PUBLIC, TestTokens.ISSUER, TestTokens.AUDIENCE);
    }
}
