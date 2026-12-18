package com.hutsko.luxmedreservator.watch;

import com.hutsko.luxmedreservator.config.WatchProperties;
import com.hutsko.luxmedreservator.luxmed.Slot;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

/** Applies the local filters LuxMed's search can't express (time of day, exact date window, doctor/clinic). */
public final class SlotFilter {

    private SlotFilter() {
    }

    public static List<Slot> apply(List<Slot> slots, WatchProperties w, LocalDateTime now) {
        LocalDate today = now.toLocalDate();
        LocalDate from = w.effectiveDateFrom(today);
        LocalDate to = w.effectiveDateTo(today);
        return slots.stream()
                .filter(s -> s.start().isAfter(now))
                .filter(s -> !s.start().toLocalDate().isBefore(from) && !s.start().toLocalDate().isAfter(to))
                .filter(s -> w.timeOfDay().matches(s.start().toLocalTime()))
                .filter(s -> w.doctorIds().isEmpty() || w.doctorIds().contains(s.doctorId()))
                .filter(s -> w.facilityIds().isEmpty()
                        || w.facilityIds().contains(s.clinicId())
                        || (s.clinicGroupId() != null && w.facilityIds().contains(s.clinicGroupId())))
                .sorted(Comparator.comparing(Slot::start))
                .toList();
    }
}
