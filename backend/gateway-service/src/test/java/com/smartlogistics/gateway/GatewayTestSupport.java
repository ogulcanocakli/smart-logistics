package com.smartlogistics.gateway;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.GenericContainer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/** Test altyapisi: bellek ici anahtarlar, sahte arka uc servis ve Redis (JVM basina bir kez). */
final class GatewayTestSupport {

    static final String ISSUER = "smartlogistics-identity";
    static final String AUDIENCE = "smartlogistics-api";

    static final KeyPair KEYS = generate();
    static final KeyPair OTHER_KEYS = generate();
    static final Path PUBLIC_KEY_FILE = writePublicKey();

    /** Sahte arka uc: gelen istekleri kaydeder ve her zaman 200 doner. */
    static final HttpServer BACKEND = startBackend();
    static final List<String> BACKEND_REQUESTS = new CopyOnWriteArrayList<>();

    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);

    static {
        REDIS.start();
    }

    private GatewayTestSupport() {
    }

    static void register(DynamicPropertyRegistry registry) {
        String backend = "http://localhost:" + BACKEND.getAddress().getPort();
        for (String name : List.of("PRODUCT", "WAREHOUSE", "INVENTORY", "ORDER", "SHIPMENT", "IDENTITY", "NOTIFICATION",
                "SEARCH", "REPORTING")) {
            registry.add(name + "_SERVICE_URL", () -> backend);
        }
        registry.add("SECURITY_JWT_PUBLIC_KEY_LOCATION", () -> "file:" + PUBLIC_KEY_FILE);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    // ------------------------------------------------------------------ tokenlar

    static String validToken() {
        return signed(KEYS, ISSUER, AUDIENCE, Instant.now(), Duration.ofMinutes(15));
    }

    static String signed(KeyPair pair, String issuer, String audience, Instant issuedAt, Duration lifetime) {
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims(issuer, audience, issuedAt, lifetime));
            jwt.sign(new RSASSASigner((RSAPrivateKey) pair.getPrivate()));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    static String unsigned() {
        return new PlainJWT(claims(ISSUER, AUDIENCE, Instant.now(), Duration.ofMinutes(15))).serialize();
    }

    /** Klasik anahtar karisikligi saldirisi: HS256, "gizli anahtar" olarak SUNUCUNUN GENEL anahtarinin baytlari. */
    static String hs256WithPublicKeyAsSecret() {
        try {
            byte[] secret = KEYS.getPublic().getEncoded();
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256),
                    claims(ISSUER, AUDIENCE, Instant.now(), Duration.ofMinutes(15)));
            jwt.sign(new MACSigner(secret));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Gecerli bir token'in govdesini (yetkileri yukselterek) degistirir; imza ESKI kalir. */
    static String tampered() {
        String[] parts = validToken().split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8)
                .replace("\"roles\":[\"REPORT_VIEWER\"]", "\"roles\":[\"ADMIN\"]")
                .replaceFirst("\"sub\":\"[^\"]*\"", "\"sub\":\"someone-else\"");
        return parts[0] + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(StandardCharsets.UTF_8))
                + "." + parts[2];
    }

    private static JWTClaimsSet claims(String issuer, String audience, Instant issuedAt, Duration lifetime) {
        return new JWTClaimsSet.Builder().subject(UUID.randomUUID().toString()).issuer(issuer).audience(audience)
                .jwtID(UUID.randomUUID().toString()).issueTime(Date.from(issuedAt))
                .expirationTime(Date.from(issuedAt.plus(lifetime))).claim("email", "user@test.local")
                .claim("roles", List.of("REPORT_VIEWER")).claim("permissions", List.of("order:read")).build();
    }

    // ------------------------------------------------------------------ yardimcilar

    private static KeyPair generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Path writePublicKey() {
        try {
            RSAPublicKey key = (RSAPublicKey) KEYS.getPublic();
            String pem = "-----BEGIN PUBLIC KEY-----\n"
                    + Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(key.getEncoded())
                    + "\n-----END PUBLIC KEY-----\n";
            Path file = Files.createTempFile("gateway-test-public", ".pem");
            Files.writeString(file, pem);
            file.toFile().deleteOnExit();
            return file;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static HttpServer startBackend() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/", exchange -> {
                String auth = exchange.getRequestHeaders().getFirst("Authorization");
                BACKEND_REQUESTS.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath() + " auth="
                        + (auth == null ? "none" : auth));
                byte[] body = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
