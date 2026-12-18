package com.hutsko.luxmedreservator.luxmed;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class LockTermRequestTest {

    private final ObjectMapper mapper = JsonMapper.builder().build();

    private static final String SEARCH = """
            {"correlationId":"corr-1","termsForService":{"termsForDays":[{"terms":[
              {"dateTimeFrom":"2026-12-18T13:00:00","dateTimeTo":"2026-12-18T13:30:00",
               "doctor":{"id":59898,"genderId":2,"academicTitle":"lek.","firstName":"A","lastName":"B"},
               "clinicId":2572,"clinic":"PF Kraków - Lublańska","clinicGroupId":353,"roomId":13976,"serviceId":9158,
               "scheduleId":19037998,"isImpediment":false,"impedimentText":"","isAdditional":false,"isTelemedicine":false}
            ]}]}}
            """;

    @Test
    void buildsBodyLikeTheWebUi() {
        Slot slot = new TermsParser(mapper).parse(SEARCH).getFirst();
        ObjectNode body = LockTermRequest.build(mapper, slot, 9158, "Konsultacja");

        assertThat(slot.correlationId()).isEqualTo("corr-1");
        assertThat(body.path("date").asString()).isEqualTo("2026-12-18T12:00:00.000Z"); // 13:00 Warsaw (CET)
        assertThat(body.path("timeFrom").asString()).isEqualTo("13:00");
        assertThat(body.path("timeTo").asString()).isEqualTo("13:30");
        assertThat(body.path("facilityId").asLong()).isEqualTo(2572);
        assertThat(body.path("roomId").asLong()).isEqualTo(13976);
        assertThat(body.path("scheduleId").asLong()).isEqualTo(19037998);
        assertThat(body.path("doctor").path("id").asLong()).isEqualTo(59898);
        assertThat(body.path("correlationId").asString()).isEqualTo("corr-1");
        assertThat(body.path("serviceVariantName").asString()).isEqualTo("Konsultacja");
    }

    @Test
    void parsesLockResultWithPrice() {
        String raw = """
                {"value":{"temporaryReservationId":700954185,
                  "valuations":[{"valuationType":4,"price":500.0}]},
                 "errors":[],"warnings":[],"hasErrors":false}
                """;
        LockResult r = LuxmedClient.parseLockResult(mapper.readTree(raw));
        assertThat(r.ok()).isTrue();
        assertThat(r.temporaryReservationId()).isEqualTo(700954185L);
        assertThat(r.price()).isEqualByComparingTo(new BigDecimal("500"));
    }

    @Test
    void conflictedVisitIsNotOk() {
        String raw = """
                {"value":{"temporaryReservationId":1,"valuations":[],"conflictedVisit":{"id":5}},"errors":[]}
                """;
        assertThat(LuxmedClient.parseLockResult(mapper.readTree(raw)).ok()).isFalse();
    }

    @Test
    void buildsConfirmBodyLikeTheWebUi() {
        Slot slot = new TermsParser(mapper).parse(SEARCH).getFirst();
        String raw = """
                {"value":{"temporaryReservationId":700974672,
                  "valuations":[{"productInContractId":167325,"productElementId":5820784,"valuationType":6,"price":0.0}]},
                 "errors":[]}
                """;
        LockResult lock = LuxmedClient.parseLockResult(mapper.readTree(raw));
        ObjectNode body = ConfirmRequest.build(mapper, slot, 9158, lock);

        assertThat(body.path("temporaryReservationId").asLong()).isEqualTo(700974672L);
        assertThat(body.path("date").asString()).isEqualTo("2026-12-18T12:00:00.000Z");
        assertThat(body.path("timeFrom").asString()).isEqualTo("13:00");
        assertThat(body.path("facilityId").asLong()).isEqualTo(2572);
        assertThat(body.path("scheduleId").asLong()).isEqualTo(19037998);
        assertThat(body.path("valuation").path("productInContractId").asLong()).isEqualTo(167325);
        assertThat(body.path("referralRequired").asBoolean()).isFalse();
    }

    @Test
    void findsServiceNameAnywhereInDictionary() {
        String dict = """
                [{"id":1,"name":"Group","children":[{"id":9158,"name":"Konsultacja internisty"}]}]
                """;
        assertThat(LuxmedClient.findName(mapper.readTree(dict), 9158)).isEqualTo("Konsultacja internisty");
        assertThat(LuxmedClient.findName(mapper.readTree(dict), 42)).isNull();
    }
}
