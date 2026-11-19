package com.yougc.util;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AesGcmCipherTest {

    private static final String KEY = Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));
    private static final String OTHER_KEY = Base64.getEncoder().encodeToString("fedcba9876543210fedcba9876543210".getBytes(StandardCharsets.UTF_8));

    private final AesGcmCipher cipher = new AesGcmCipher(KEY);

    @Test
    void encryptThenDecryptGivesTheOriginalText() {
        String address = "12 rue de la Paix, 75002 Paris — étage 3 ✓";
        String encrypted = cipher.encrypt(address);
        assertThat(encrypted).doesNotContain("Paix").doesNotContain("Paris");
        assertThat(cipher.decrypt(encrypted)).isEqualTo(address);
    }

    @Test
    void sameTextEncryptsDifferentlyEachTime() {
        assertThat(cipher.encrypt("12 rue de la Paix")).isNotEqualTo(cipher.encrypt("12 rue de la Paix"));
    }

    @Test
    void anAlteredCiphertextIsRejected() {
        byte[] raw = Base64.getDecoder().decode(cipher.encrypt("12 rue de la Paix"));
        raw[raw.length - 1] ^= 0x01;
        String tampered = Base64.getEncoder().encodeToString(raw);
        assertThatThrownBy(() -> cipher.decrypt(tampered)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aWrongKeyCannotDecrypt() {
        String encrypted = cipher.encrypt("secret");
        assertThatThrownBy(() -> new AesGcmCipher(OTHER_KEY).decrypt(encrypted)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void truncatedDataIsRejected() {
        assertThatThrownBy(() -> cipher.decrypt(Base64.getEncoder().encodeToString(new byte[5]))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theKeyMustBeConfiguredBase64Of32Bytes() {
        assertThatThrownBy(() -> new AesGcmCipher(null)).isInstanceOf(IllegalStateException.class).hasMessageContaining("not configured");
        assertThatThrownBy(() -> new AesGcmCipher(" ")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new AesGcmCipher("not base64 !!")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new AesGcmCipher(Base64.getEncoder().encodeToString(new byte[16]))).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 bytes");
    }
}
