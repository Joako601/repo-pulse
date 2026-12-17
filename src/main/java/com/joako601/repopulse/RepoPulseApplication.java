package com.joako601.repopulse;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class RepoPulseApplication {

    public static void main(String[] args) {
        SpringApplication.run(RepoPulseApplication.class, args);
    }
}
