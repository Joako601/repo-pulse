package com.joako601.repopulse.health.config;

import com.joako601.repopulse.health.domain.HealthRules;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class HealthConfiguration {

    /** Built at startup, so that contradictory limits stop the application instead of failing requests. */
    @Bean
    HealthRules healthRules(HealthProperties properties) {
        return properties.rules();
    }
}
