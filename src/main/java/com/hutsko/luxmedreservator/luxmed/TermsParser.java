package com.hutsko.luxmedreservator.luxmed;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/** Parses the JSON of {@code NewPortal/terms/index} into {@link Slot}s. */
public final class TermsParser {

    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");

    private final ObjectMapper mapper;

    public TermsParser(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public List<Slot> parse(String json) {
        JsonNode root = mapper.readTree(json);
        String correlationId = root.path("correlationId").asString(null);
        List<Slot> slots = new ArrayList<>();
        for (JsonNode day : root.path("termsForService").path("termsForDays")) {
            for (JsonNode term : day.path("terms")) {
                JsonNode doctor = term.path("doctor");
                String name = String.join(" ",
                        doctor.path("academicTitle").asString(""),
                        doctor.path("firstName").asString(""),
                        doctor.path("lastName").asString("")).trim().replaceAll("\\s+", " ");
                JsonNode group = term.path("clinicGroupId");
                slots.add(new Slot(
                        parseDateTime(term.path("dateTimeFrom").asString()),
                        doctor.path("id").asLong(),
                        name,
                        term.path("clinicId").asLong(),
                        group.isMissingNode() || group.isNull() ? null : group.asLong(),
                        term.path("clinic").asString(""),
                        term.path("serviceId").asLong(),
                        term.toString(),
                        correlationId));
            }
        }
        return slots;
    }

    /** LuxMed sends either local "2026-12-20T08:30:00" or an offset form; normalise to Warsaw local time. */
    public static LocalDateTime parseDateTime(String value) {
        try {
            return OffsetDateTime.parse(value).atZoneSameInstant(WARSAW).toLocalDateTime();
        } catch (Exception ignored) {
            return LocalDateTime.parse(value);
        }
    }
}
