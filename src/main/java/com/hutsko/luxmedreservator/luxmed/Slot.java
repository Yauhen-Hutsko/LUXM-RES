package com.hutsko.luxmedreservator.luxmed;

import java.time.LocalDateTime;

/**
 * A free visit slot ("term") returned by the LuxMed search.
 * {@code rawTerm} keeps the original JSON so the booking step can send its fields back as-is.
 */
public record Slot(
        LocalDateTime start,
        long doctorId,
        String doctorName,
        long clinicId,
        Long clinicGroupId,
        String clinicName,
        long serviceId,
        String rawTerm,
        String correlationId
) {
    public Slot(LocalDateTime start, long doctorId, String doctorName, long clinicId, Long clinicGroupId,
                String clinicName, long serviceId, String rawTerm) {
        this(start, doctorId, doctorName, clinicId, clinicGroupId, clinicName, serviceId, rawTerm, null);
    }

    /** Stable identity used to avoid notifying/booking the same slot twice. */
    public String key() {
        return start + "|" + doctorId + "|" + clinicId + "|" + serviceId;
    }
}
