package com.joako601.repopulse;

import org.springframework.boot.SpringApplication;

/**
 * Runs the application locally against a throwaway PostgreSQL container: {@code ./gradlew bootTestRun}.
 */
public class TestRepoPulseApplication {

    public static void main(String[] args) {
        SpringApplication.from(RepoPulseApplication::main)
                .with(TestcontainersConfiguration.class)
                .run(args);
    }
}
