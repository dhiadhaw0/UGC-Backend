package com.yougc.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TokenHasherTest {

    @Test
    void generatedTokensAreUrlSafeAndUnique() {
        String a = TokenHasher.generate(32);
        String b = TokenHasher.generate(32);

        assertThat(a).isNotEqualTo(b).matches("[A-Za-z0-9_-]{43}");
    }

    @Test
    void sha256IsDeterministicHexOfFixedLength() {
        assertThat(TokenHasher.sha256Hex("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        assertThat(TokenHasher.sha256Hex("abc")).isEqualTo(TokenHasher.sha256Hex("abc"));
        assertThat(TokenHasher.sha256Hex("abd")).isNotEqualTo(TokenHasher.sha256Hex("abc"));
    }
}
