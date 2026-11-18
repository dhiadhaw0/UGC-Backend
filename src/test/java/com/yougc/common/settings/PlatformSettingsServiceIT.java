package com.yougc.common.settings;

import com.yougc.common.exception.ResourceNotFoundException;
import com.yougc.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;

import static com.yougc.common.settings.PlatformSettingsService.Keys;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlatformSettingsServiceIT extends AbstractIntegrationTest {

    @Autowired
    PlatformSettingsService settings;

    @Test
    void flywaySeedsTheBusinessDefaultsFromTheSpec() {
        assertThat(settings.getHours(Keys.INVITE_EXPIRY_HOURS)).isEqualTo(Duration.ofHours(48));
        assertThat(settings.getInt(Keys.MAX_REVISIONS)).isEqualTo(2);
        assertThat(settings.getDays(Keys.AUTO_APPROVE_DAYS)).isEqualTo(Duration.ofDays(7));
        assertThat(settings.getDecimal(Keys.PLATFORM_FEE_PERCENT)).isEqualByComparingTo(new BigDecimal("15"));
        assertThat(settings.getString(Keys.DEADLINE_REMINDER_HOURS)).isEqualTo("48,24");
        assertThat(settings.getInt(Keys.LOGIN_MAX_FAILED_ATTEMPTS)).isEqualTo(5);
        assertThat(settings.getInt(Keys.BULK_OFFERS_PER_MINUTE)).isEqualTo(50);
    }

    @Test
    void settingCanBeUpdated() {
        settings.update(Keys.LOGIN_LOCK_MINUTES, "30", UUID.randomUUID());

        assertThat(settings.getInt(Keys.LOGIN_LOCK_MINUTES)).isEqualTo(30);

        settings.update(Keys.LOGIN_LOCK_MINUTES, "15", null);
    }

    @Test
    void unknownSettingIsReportedAsNotFound() {
        assertThat(settings.find("does_not_exist")).isEmpty();
        assertThatThrownBy(() -> settings.getString("does_not_exist"))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> settings.update("does_not_exist", "1", null))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}
