package com.yougc.config;

import com.yougc.util.AesGcmCipher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class CryptoConfig {

    @Bean
    public AesGcmCipher fieldCipher(CryptoProperties properties) {
        return new AesGcmCipher(properties.key());
    }
}
