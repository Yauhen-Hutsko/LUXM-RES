package com.hutsko.luxmedreservator.luxmed;

import java.time.LocalDate;
import java.util.List;

public record SearchQuery(
        long cityId,
        long serviceVariantId,
        List<Long> facilityIds,
        List<Long> doctorIds,
        LocalDate dateFrom,
        LocalDate dateTo
) {
}
