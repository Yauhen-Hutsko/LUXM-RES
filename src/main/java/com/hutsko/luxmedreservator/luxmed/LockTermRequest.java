package com.hutsko.luxmedreservator.luxmed;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/** Builds the JSON body of {@code Reservation/LockTerm} from a search term, mirroring what the web UI sends. */
public final class LockTermRequest {

    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter ISO_MILLIS_Z = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'");

    private LockTermRequest() {
    }

    public static ObjectNode build(ObjectMapper mapper, Slot slot, long serviceVariantId, String serviceVariantName,
                                   boolean poz) {
        JsonNode term = mapper.readTree(slot.rawTerm());
        JsonNode doctor = term.path("doctor");
        LocalDateTime from = TermsParser.parseDateTime(term.path("dateTimeFrom").asString());
        String toRaw = term.path("dateTimeTo").asString(null);
        LocalDateTime to = toRaw == null ? from.plusMinutes(30) : TermsParser.parseDateTime(toRaw);

        ObjectNode body = mapper.createObjectNode();
        body.put("serviceVariantId", serviceVariantId);
        body.put("serviceVariantName", serviceVariantName);
        body.put("facilityId", term.path("clinicId").asLong());
        body.put("facilityName", term.path("clinic").asString(""));
        body.put("roomId", term.path("roomId").asLong());
        body.put("scheduleId", term.path("scheduleId").asLong());
        body.put("date", from.atZone(WARSAW).withZoneSameInstant(ZoneOffset.UTC).format(ISO_MILLIS_Z));
        body.put("timeFrom", from.format(HH_MM));
        body.put("timeTo", to.format(HH_MM));
        body.put("doctorId", doctor.path("id").asLong());
        ObjectNode doc = body.putObject("doctor");
        doc.put("id", doctor.path("id").asLong());
        doc.put("academicTitle", doctor.path("academicTitle").asString(""));
        doc.put("firstName", doctor.path("firstName").asString(""));
        doc.put("lastName", doctor.path("lastName").asString(""));
        body.put("isAdditional", term.path("isAdditional").asBoolean(false));
        body.put("isImpediment", term.path("isImpediment").asBoolean(false));
        body.put("impedimentText", term.path("impedimentText").asString(""));
        body.put("isPreparationRequired", false);
        body.putArray("preparationItems");
        body.putNull("referralId");
        body.putNull("eReferralId");
        body.putNull("referralTypeId");
        body.putNull("parentReservationId");
        if (slot.correlationId() != null) body.put("correlationId", slot.correlationId()); else body.putNull("correlationId");
        body.putNull("executedTriageId");
        body.put("isTelemedicine", term.path("isTelemedicine").asBoolean(false));
        body.put("isPoz", poz);
        body.put("isRehabilitation", false);
        body.put("isOnWhiteList", false);
        body.putNull("rehabilitationTermContext");
        body.put("isVideoConsultation", false);
        return body;
    }
}
