package com.yougc.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

@TestConfiguration
public class TestSupportConfig {

    @Bean
    @Primary
    public TestClock testClock() {
        return new TestClock();
    }

    @Bean
    @Primary
    public RecordingEmailSender recordingEmailSender() {
        return new RecordingEmailSender();
    }

    @Bean
    public TestData testData(JdbcTemplate jdbc) {
        return new TestData(jdbc);
    }

    @Bean
    public TestEvents testEvents() {
        return new TestEvents();
    }
}
