package com.example.imageserver.analytics;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.HexFormat;

/**
 * Anonymous visitor id: SHA-256 of a secret salt + IP address + User-Agent. The salt is random,
 * only kept in memory and replaced every day, so the same visitor gets a different hash tomorrow
 * and the IP address cannot be recovered from the database. (After a restart the salt is new too,
 * so a visitor from earlier that day is then counted once more.)
 */
@Component
class VisitorHasher {

    private final SecureRandom random = new SecureRandom();
    private LocalDate saltDay;
    private byte[] salt;

    String hash(LocalDate day, String ip, String userAgent) {
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            sha256.update(saltFor(day));
            sha256.update((ip + "\n" + userAgent).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(sha256.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }

    private synchronized byte[] saltFor(LocalDate day) {
        if (!day.equals(saltDay)) {
            salt = new byte[32];
            random.nextBytes(salt);
            saltDay = day;
        }
        return salt;
    }
}
