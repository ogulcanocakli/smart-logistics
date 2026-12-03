package com.smartlogistics.security.testing;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;

/**
 * Yalnizca testler icin bellekte uretilen RSA anahtar cifti (JVM basina bir kez). Repoda hicbir ozel anahtar
 * bulunmaz; gercek ortamlarda anahtarlar scripts/generate-jwt-keys.sh ile uretilir.
 */
public final class TestKeys {

    public static final RSAPublicKey PUBLIC;
    public static final RSAPrivateKey PRIVATE;

    static {
        KeyPair pair = generate();
        PUBLIC = (RSAPublicKey) pair.getPublic();
        PRIVATE = (RSAPrivateKey) pair.getPrivate();
    }

    private TestKeys() {
    }

    /** Baska bir anahtar cifti: "yanlis anahtarla imzalanmis token" senaryolari icin. */
    public static KeyPair generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
