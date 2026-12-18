package com.hutsko.luxmedreservator.watch;

import com.hutsko.luxmedreservator.config.TimeOfDay;
import com.hutsko.luxmedreservator.config.WatchSettings;

import java.math.BigDecimal;
import com.hutsko.luxmedreservator.luxmed.Slot;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SlotFilterTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 17, 18, 0);

    private static Slot slot(String when, long doctor, long clinic) {
        return new Slot(LocalDateTime.parse(when), doctor, "Dr " + doctor, clinic, null, "Clinic " + clinic, 1, "{}");
    }

    private static WatchSettings watch(TimeOfDay tod, List<Long> clinics, List<Long> doctors, LocalDate to) {
        return new WatchSettings(1L, 2L, null, false, clinics, doctors, null, to, 30, tod, true, BigDecimal.ZERO, true);
    }

    private final List<Slot> slots = List.of(
            slot("2026-12-17T10:00", 1, 10),   // past
            slot("2026-12-18T08:00", 1, 10),   // morning
            slot("2026-12-18T13:00", 2, 10),   // afternoon
            slot("2026-12-18T17:30", 2, 20),   // evening
            slot("2027-02-01T08:00", 1, 10));  // outside 30-day window

    @Test
    void anyTimeKeepsFutureSlotsInsideWindowSorted() {
        assertThat(SlotFilter.apply(slots, watch(TimeOfDay.ANY, List.of(), List.of(), null), NOW))
                .extracting(s -> s.start().getHour())
                .containsExactly(8, 13, 17);
    }

    @Test
    void morningAndEvening() {
        assertThat(SlotFilter.apply(slots, watch(TimeOfDay.MORNING, List.of(), List.of(), null), NOW))
                .extracting(s -> s.start().getHour()).containsExactly(8);
        assertThat(SlotFilter.apply(slots, watch(TimeOfDay.EVENING, List.of(), List.of(), null), NOW))
                .extracting(s -> s.start().getHour()).containsExactly(17);
    }

    @Test
    void doctorAndClinicFilters() {
        assertThat(SlotFilter.apply(slots, watch(TimeOfDay.ANY, List.of(20L), List.of(), null), NOW))
                .extracting(Slot::clinicId).containsExactly(20L);
        assertThat(SlotFilter.apply(slots, watch(TimeOfDay.ANY, List.of(), List.of(1L), null), NOW))
                .extracting(Slot::doctorId).containsExactly(1L);
    }

    @Test
    void explicitDateTo() {
        assertThat(SlotFilter.apply(slots, watch(TimeOfDay.ANY, List.of(), List.of(), LocalDate.of(2026, 12, 17)), NOW))
                .isEmpty();
    }
}
