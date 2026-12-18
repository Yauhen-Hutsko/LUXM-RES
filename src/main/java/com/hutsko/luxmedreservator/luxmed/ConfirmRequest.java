package com.hutsko.luxmedreservator.luxmed;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** Builds the JSON body of {@code Reservation/Confirm}, mirroring what the web UI sends after LockTerm. */
public final class ConfirmRequest {

    private ConfirmRequest() {
    }

    public static ObjectNode build(ObjectMapper mapper, Slot slot, long serviceVariantId, LockResult lock) {
        ObjectNode locked = LockTermRequest.build(mapper, slot, serviceVariantId, "", false);
        ObjectNode body = mapper.createObjectNode();
        body.put("serviceVariantId", serviceVariantId);
        body.putNull("executedTriageId");
        body.set("doctorId", locked.get("doctorId"));
        body.set("facilityId", locked.get("facilityId"));
        body.set("roomId", locked.get("roomId"));
        body.put("temporaryReservationId", lock.temporaryReservationId());
        body.putNull("referralId");
        body.putNull("eReferralId");
        body.set("date", locked.get("date"));
        body.set("timeFrom", locked.get("timeFrom"));
        body.putNull("parentReservationId");
        body.put("referralRequired", false);
        body.putNull("valuationId");
        body.set("scheduleId", locked.get("scheduleId"));
        if (lock.valuation() != null) {
            body.set("valuation", lock.valuation());
        } else {
            body.putNull("valuation");
        }
        return body;
    }
}
