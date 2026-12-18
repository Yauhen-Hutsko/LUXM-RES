package com.hutsko.luxmedreservator.config;

import java.time.LocalTime;

/** Coarse time-of-day preference for a visit. */
public enum TimeOfDay {
    ANY(LocalTime.MIN, LocalTime.MAX),
    MORNING(LocalTime.MIN, LocalTime.NOON),
    AFTERNOON(LocalTime.NOON, LocalTime.of(16, 0)),
    EVENING(LocalTime.of(16, 0), LocalTime.MAX);

    private final LocalTime from;
    private final LocalTime to;

    TimeOfDay(LocalTime from, LocalTime to) {
        this.from = from;
        this.to = to;
    }

    /** Inclusive start, exclusive end (except ANY/EVENING, which run to end of day). */
    public boolean matches(LocalTime time) {
        return !time.isBefore(from) && (to == LocalTime.MAX || time.isBefore(to));
    }
}
