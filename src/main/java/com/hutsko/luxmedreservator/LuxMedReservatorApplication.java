package com.hutsko.luxmedreservator;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@ConfigurationPropertiesScan
public class LuxMedReservatorApplication {

    public static void main(String[] args) {
        SpringApplication.run(LuxMedReservatorApplication.class, args);
    }
}
