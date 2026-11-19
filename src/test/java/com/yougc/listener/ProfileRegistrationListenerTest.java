package com.yougc.listener;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ProfileRegistrationListenerTest {

    @Test
    void slugStripsAccentsAndSymbols() {
        assertThat(ProfileRegistrationListener.slug("Élodie Martin")).isEqualTo("elodie_martin");
        assertThat(ProfileRegistrationListener.slug("  DJ  K!ller  ")).isEqualTo("dj_k_ller");
    }

    @Test
    void slugIsPaddedWhenTooShortAndTruncatedWhenTooLong() {
        assertThat(ProfileRegistrationListener.slug("Jo")).isEqualTo("creator_jo");
        assertThat(ProfileRegistrationListener.slug("!!")).hasSizeGreaterThanOrEqualTo(3);
        assertThat(ProfileRegistrationListener.slug("a".repeat(80))).hasSize(30);
    }
}
