package com.smartwebplanner.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * Hex SHA-256(salt + password), matching SHA2(CONCAT(salt, pw), 256) in
 * sql/seed.sql, so the seeded demo accounts keep working.
 */
public class Sha256PasswordHasher implements PasswordHasher {

    private static final HexFormat HEX = HexFormat.of();
    private final SecureRandom random = new SecureRandom();

    @Override
    public String newSalt() {
        byte[] salt = new byte[16]; // 16 bytes = 32 hex characters
        random.nextBytes(salt);
        return HEX.formatHex(salt);
    }

    @Override
    public String hash(String salt, String password) {
        return HEX.formatHex(digest(salt, password));
    }

    @Override
    public boolean matches(String password, String salt, String storedHash) {
        try {
            return MessageDigest.isEqual(digest(salt, password), HEX.parseHex(storedHash));
        } catch (IllegalArgumentException e) { // stored hash isn't valid hex
            return false;
        }
    }

    private static byte[] digest(String salt, String password) {
        try {
            return MessageDigest.getInstance("SHA-256")
                .digest((salt + password).getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required on every Java platform", e);
        }
    }
}
