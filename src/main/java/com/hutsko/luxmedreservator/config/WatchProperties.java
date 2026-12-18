package com.hutsko.luxmedreservator.config;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;

/**
 * What to look for. Bound from WATCH_* variables (.env).
 *
 * @param cityId           LuxMed city id (Krakow); see the dictionary mode to discover ids
 * @param serviceVariantId LuxMed service (specialty/consultation) id
 * @param facilityIds      clinic ids to accept, empty = any clinic in the city
 * @param doctorIds        doctor ids to accept, empty = any doctor
 * @param dateFrom         earliest acceptable visit day, empty = today
 * @param dateTo           latest acceptable visit day, empty = today + daysAhead
 * @param daysAhead        search window when dateTo is not set
 * @param timeOfDay        ANY, MORNING (&lt;12), AFTERNOON (12-16), EVENING (&ge;16)
 * @param pollInterval     base delay between searches
 * @param pollJitter       random extra delay added to every poll, to look less bot-like
 */
@Validated
@ConfigurationProperties(prefix = "watch")
public record WatchProperties(
        Long cityId,
        Long serviceVariantId,
        List<Long> facilityIds,
        List<Long> doctorIds,
        LocalDate dateFrom,
        LocalDate dateTo,
        Integer daysAhead,
        @NotNull TimeOfDay timeOfDay,
        @NotNull Duration pollInterval,
        @NotNull Duration pollJitter
) {
    public WatchProperties {
        facilityIds = facilityIds == null ? List.of() : List.copyOf(facilityIds);
        doctorIds = doctorIds == null ? List.of() : List.copyOf(doctorIds);
        if (daysAhead == null) daysAhead = 30;
        if (timeOfDay == null) timeOfDay = TimeOfDay.ANY;
        if (pollInterval == null) pollInterval = Duration.ofMinutes(4);
        if (pollJitter == null) pollJitter = Duration.ofSeconds(90);
    }

    public boolean configured() {
        return cityId != null && serviceVariantId != null;
    }

    public LocalDate effectiveDateFrom(LocalDate today) {
        return dateFrom == null || dateFrom.isBefore(today) ? today : dateFrom;
    }

    public LocalDate effectiveDateTo(LocalDate today) {
        return dateTo != null ? dateTo : today.plusDays(daysAhead);
    }
}
