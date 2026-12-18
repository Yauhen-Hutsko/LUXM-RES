package com.hutsko.luxmedreservator.watch;

import com.hutsko.luxmedreservator.config.TimeOfDay;
import com.hutsko.luxmedreservator.config.WatchSettings;
import com.hutsko.luxmedreservator.luxmed.LockResult;
import com.hutsko.luxmedreservator.luxmed.LuxmedClient;
import com.hutsko.luxmedreservator.luxmed.LuxmedException;
import com.hutsko.luxmedreservator.luxmed.Slot;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BookerTest {

    private final LuxmedClient luxmed = mock(LuxmedClient.class);
    private final Booker booker = new Booker(luxmed);
    private final Slot slot = new Slot(LocalDateTime.of(2026, 12, 20, 9, 0), 1, "Dr", 2, null, "Clinic", 9158, "{}");

    private static WatchSettings settings(String maxPrice) {
        return new WatchSettings(3L, 9158L, "Konsultacja", true, List.of(), List.of(), null, null, 30,
                TimeOfDay.ANY, true, new BigDecimal(maxPrice), true);
    }

    private static LockResult lock(String price) {
        return new LockResult(77L, new BigDecimal(price), null, false, List.of());
    }

    @Test
    void booksCoveredVisitAndPassesPozFlag() {
        when(luxmed.lockTerm(any(), anyLong(), anyString(), anyBoolean())).thenReturn(lock("0"));
        when(luxmed.confirm(any(), anyLong(), any())).thenReturn(1234L);

        assertThat(booker.book(slot, settings("0"))).isEqualTo(new Booker.Outcome.Booked(1234L));
        verify(luxmed).lockTerm(slot, 9158L, "Konsultacja", true);
        verify(luxmed, never()).releaseTerm(anyLong());
    }

    @Test
    void releasesPaidVisitAboveLimit() {
        when(luxmed.lockTerm(any(), anyLong(), anyString(), anyBoolean())).thenReturn(lock("500"));

        assertThat(booker.book(slot, settings("0"))).isInstanceOf(Booker.Outcome.Skipped.class);
        verify(luxmed).releaseTerm(77L);
        verify(luxmed, never()).confirm(any(), anyLong(), any());
    }

    @Test
    void paidVisitWithinLimitIsBooked() {
        when(luxmed.lockTerm(any(), anyLong(), anyString(), anyBoolean())).thenReturn(lock("150"));
        when(luxmed.confirm(any(), anyLong(), any())).thenReturn(9L);

        assertThat(booker.book(slot, settings("200"))).isEqualTo(new Booker.Outcome.Booked(9L));
    }

    @Test
    void releasesWhenConfirmFails() {
        when(luxmed.lockTerm(any(), anyLong(), anyString(), anyBoolean())).thenReturn(lock("0"));
        when(luxmed.confirm(any(), anyLong(), any())).thenThrow(new LuxmedException("boom", false));

        assertThatThrownBy(() -> booker.book(slot, settings("0"))).isInstanceOf(LuxmedException.class);
        verify(luxmed).releaseTerm(eq(77L));
    }
}
