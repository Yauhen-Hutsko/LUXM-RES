package com.hutsko.luxmedreservator.watch;

import com.hutsko.luxmedreservator.config.AutobookProperties;
import com.hutsko.luxmedreservator.config.TimeOfDay;
import com.hutsko.luxmedreservator.config.WatchProperties;
import com.hutsko.luxmedreservator.luxmed.LockResult;
import com.hutsko.luxmedreservator.luxmed.LuxmedClient;
import com.hutsko.luxmedreservator.luxmed.LuxmedException;
import com.hutsko.luxmedreservator.luxmed.Slot;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BookerTest {

    private final LuxmedClient luxmed = mock(LuxmedClient.class);
    private final WatchProperties watch = new WatchProperties(3L, 9158L, List.of(), List.of(), null, null, 30,
            TimeOfDay.ANY, Duration.ofMinutes(4), Duration.ZERO);
    private final Slot slot = new Slot(LocalDateTime.of(2026, 12, 20, 9, 0), 1, "Dr", 2, null, "Clinic", 9158, "{}");

    private Booker booker(String maxPrice) {
        when(luxmed.serviceName(9158L)).thenReturn("Konsultacja");
        return new Booker(luxmed, new AutobookProperties(true, new BigDecimal(maxPrice)), watch);
    }

    private static LockResult lock(String price) {
        return new LockResult(77L, new BigDecimal(price), null, false, List.of());
    }

    @Test
    void booksCoveredVisit() {
        Booker b = booker("0");
        when(luxmed.lockTerm(any(), anyLong(), anyString())).thenReturn(lock("0"));
        when(luxmed.confirm(any(), anyLong(), any())).thenReturn(1234L);

        assertThat(b.book(slot)).isEqualTo(new Booker.Outcome.Booked(1234L));
        verify(luxmed, never()).releaseTerm(anyLong());
    }

    @Test
    void releasesPaidVisitAboveLimit() {
        Booker b = booker("0");
        when(luxmed.lockTerm(any(), anyLong(), anyString())).thenReturn(lock("500"));

        assertThat(b.book(slot)).isInstanceOf(Booker.Outcome.Skipped.class);
        verify(luxmed).releaseTerm(77L);
        verify(luxmed, never()).confirm(any(), anyLong(), any());
    }

    @Test
    void releasesWhenConfirmFails() {
        Booker b = booker("0");
        when(luxmed.lockTerm(any(), anyLong(), anyString())).thenReturn(lock("0"));
        when(luxmed.confirm(any(), anyLong(), any())).thenThrow(new LuxmedException("boom", false));

        assertThatThrownBy(() -> b.book(slot)).isInstanceOf(LuxmedException.class);
        verify(luxmed).releaseTerm(eq(77L));
    }
}
