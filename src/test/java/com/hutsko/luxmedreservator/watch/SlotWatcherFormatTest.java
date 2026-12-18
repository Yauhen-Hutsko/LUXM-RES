package com.hutsko.luxmedreservator.watch;

import com.hutsko.luxmedreservator.luxmed.Slot;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SlotWatcherFormatTest {

    private final Slot slot = new Slot(LocalDateTime.of(2026, 12, 21, 8, 30), 1, "lek. Anna Nowak", 2, null,
            "LX Kraków - Kapelanka", 4448, "{}");

    @Test
    void alertExplainsWhySlotWasNotBooked() {
        String msg = SlotWatcher.format(List.of(slot), Map.of(slot.key(), "costs 250 PLN (limit 0 PLN)"));
        assertThat(msg).contains("did NOT book", "lek. Anna Nowak", "costs 250 PLN (limit 0 PLN)");
    }

    @Test
    void plainAlertWhenAutobookIsOff() {
        assertThat(SlotWatcher.format(List.of(slot), Map.of())).startsWith("New LuxMed slot(s):").doesNotContain("NOT");
    }
}
