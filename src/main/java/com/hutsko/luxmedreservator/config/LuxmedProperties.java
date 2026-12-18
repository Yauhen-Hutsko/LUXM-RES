package com.hutsko.luxmedreservator.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * LuxMed Patient Portal credentials. Bound from LUXMED_LOGIN / LUXMED_PASSWORD (.env).
 */
@Validated
@ConfigurationProperties(prefix = "luxmed")
public record LuxmedProperties(
        @NotBlank String login,
        @NotBlank String password,
        String baseUrl,
        String dataDir,
        String deviceName
) {
    public LuxmedProperties {
        if (baseUrl == null || baseUrl.isBlank()) {
            baseUrl = "https://portalpacjenta.luxmed.pl/PatientPortal";
        }
        if (dataDir == null || dataDir.isBlank()) {
            dataDir = "data";
        }
        if (deviceName == null || deviceName.isBlank()) {
            deviceName = "LuxMed reservator";
        }
    }

    @Override
    public String toString() {
        return "LuxmedProperties[login=" + login + ", password=***, baseUrl=" + baseUrl + "]";
    }
}
