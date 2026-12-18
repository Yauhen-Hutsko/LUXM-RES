package com.hutsko.luxmedreservator.config;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * The live, user-editable search settings (changed from Telegram, saved to DATA_DIR/watch.json).
 * Initial values come from .env (WATCH_* / AUTOBOOK_*).
 */
public record WatchSettings(
        Long cityId,
        Long serviceVariantId,
        String serviceName,
        boolean servicePoz,
        List<Long> facilityIds,
        List<Long> doctorIds,
        LocalDate dateFrom,
        LocalDate dateTo,
        int daysAhead,
        TimeOfDay timeOfDay,
        boolean autobook,
        BigDecimal maxPrice,
        boolean active
) {
    public WatchSettings {
        facilityIds = facilityIds == null ? List.of() : List.copyOf(facilityIds);
        doctorIds = doctorIds == null ? List.of() : List.copyOf(doctorIds);
        if (daysAhead <= 0) daysAhead = 30;
        if (timeOfDay == null) timeOfDay = TimeOfDay.ANY;
        if (maxPrice == null) maxPrice = BigDecimal.ZERO;
    }

    public static WatchSettings from(WatchProperties w, AutobookProperties a) {
        return new WatchSettings(w.cityId(), w.serviceVariantId(), null, false, w.facilityIds(), w.doctorIds(),
                w.dateFrom(), w.dateTo(), w.daysAhead(), w.timeOfDay(), a.enabled(), a.maxPrice(), true);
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

    public WatchSettings withService(long id, String name, boolean poz) {
        // a different service has different clinics/doctors, so reset those
        return new WatchSettings(cityId, id, name, poz, List.of(), List.of(), dateFrom, dateTo, daysAhead, timeOfDay,
                autobook, maxPrice, active);
    }

    public WatchSettings withFacilities(List<Long> ids) {
        return new WatchSettings(cityId, serviceVariantId, serviceName, servicePoz, ids, doctorIds, dateFrom, dateTo,
                daysAhead, timeOfDay, autobook, maxPrice, active);
    }

    public WatchSettings withDoctors(List<Long> ids) {
        return new WatchSettings(cityId, serviceVariantId, serviceName, servicePoz, facilityIds, ids, dateFrom, dateTo,
                daysAhead, timeOfDay, autobook, maxPrice, active);
    }

    public WatchSettings withDates(LocalDate from, LocalDate to, int days) {
        return new WatchSettings(cityId, serviceVariantId, serviceName, servicePoz, facilityIds, doctorIds, from, to,
                days, timeOfDay, autobook, maxPrice, active);
    }

    public WatchSettings withTimeOfDay(TimeOfDay t) {
        return new WatchSettings(cityId, serviceVariantId, serviceName, servicePoz, facilityIds, doctorIds, dateFrom,
                dateTo, daysAhead, t, autobook, maxPrice, active);
    }

    public WatchSettings withAutobook(boolean on, BigDecimal price) {
        return new WatchSettings(cityId, serviceVariantId, serviceName, servicePoz, facilityIds, doctorIds, dateFrom,
                dateTo, daysAhead, timeOfDay, on, price, active);
    }

    public WatchSettings withActive(boolean on) {
        return new WatchSettings(cityId, serviceVariantId, serviceName, servicePoz, facilityIds, doctorIds, dateFrom,
                dateTo, daysAhead, timeOfDay, autobook, maxPrice, on);
    }
}
