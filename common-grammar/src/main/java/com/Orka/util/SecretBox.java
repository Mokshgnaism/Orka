package com.Orka.util;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Encrypts the secrets of people before they reach the database. Whoever gets hold of the database alone, or of a
 * backup of it, cannot read them; the key is only in the settings.
 */
@Component
public class SecretBox {
    private static final int NONCE = 12;
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public SecretBox(@Value("${ORKA_SECRET_KEY:}") String key) {
        this.key = key.length() < 32 ? null : new SecretKeySpec(sha256(key), "AES");
    }

    /** False when there is no key of 32 characters or more. Then nothing is stored, rather than something readable. */
    public boolean isReady() {
        return key != null;
    }

    /** @param owner and name are bound to the result: moved to another row it cannot be opened */
    public String seal(String owner, String name, String value) {
        byte[] nonce = new byte[NONCE];
        random.nextBytes(nonce);
        byte[] sealed = run(Cipher.ENCRYPT_MODE, nonce, owner, name, value.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(ByteBuffer.allocate(NONCE + sealed.length).put(nonce).put(sealed).array());
    }

    /** @throws IllegalStateException when the key has changed since, or the stored text was tampered with */
    public String open(String owner, String name, String sealed) {
        byte[] all = Base64.getDecoder().decode(sealed);
        byte[] nonce = java.util.Arrays.copyOf(all, NONCE);
        return new String(run(Cipher.DECRYPT_MODE, nonce, owner, name, java.util.Arrays.copyOfRange(all, NONCE, all.length)), StandardCharsets.UTF_8);
    }

    private byte[] run(int mode, byte[] nonce, String owner, String name, byte[] input) {
        if (key == null) {
            throw new IllegalStateException("ORKA_SECRET_KEY is not set");
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, key, new GCMParameterSpec(128, nonce));
            cipher.updateAAD((owner + "\u0000" + name).getBytes(StandardCharsets.UTF_8));
            return cipher.doFinal(input);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("a secret cannot be " + (mode == Cipher.ENCRYPT_MODE ? "encrypted" : "decrypted; was ORKA_SECRET_KEY changed?"), e);
        }
    }

    private static byte[] sha256(String text) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
