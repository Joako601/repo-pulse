package com.joako601.repopulse.shared.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enables {@code @Scheduled} jobs (inbox worker, event resubmission) and {@code @Async}, which
 * {@code @ApplicationModuleListener} relies on. With virtual threads enabled, Spring Boot backs
 * both with virtual-thread executors.
 */
@Configuration(proxyBeanMethods = false)
@EnableAsync
@EnableScheduling
class SchedulingConfiguration {
}
