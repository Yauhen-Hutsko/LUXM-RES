package com.hutsko.luxmedreservator.luxmed;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TermsParserTest {

    private static final String JSON = """
            {"termsForService":{"termsForDays":[
              {"day":"2026-12-21T00:00:00","terms":[
                {"dateTimeFrom":"2026-12-21T08:30:00","clinicId":7,"clinicGroupId":70,"clinic":"LX Kraków - Kapelanka",
                 "serviceId":4502,"doctor":{"id":111,"academicTitle":"lek.","firstName":"Anna","lastName":"Nowak"}},
                {"dateTimeFrom":"2026-12-21T17:15:00+01:00","clinicId":8,"clinic":"LX Kraków - Galeria",
                 "serviceId":4502,"doctor":{"id":222,"academicTitle":"","firstName":"Jan","lastName":"Kowalski"}}
              ]}
            ]}}
            """;

    @Test
    void parsesTerms() {
        List<Slot> slots = new TermsParser(JsonMapper.builder().build()).parse(JSON);

        assertThat(slots).hasSize(2);
        Slot first = slots.getFirst();
        assertThat(first.start()).isEqualTo(LocalDateTime.of(2026, 12, 21, 8, 30));
        assertThat(first.doctorName()).isEqualTo("lek. Anna Nowak");
        assertThat(first.clinicGroupId()).isEqualTo(70L);
        assertThat(slots.get(1).start()).isEqualTo(LocalDateTime.of(2026, 12, 21, 17, 15));
        assertThat(slots.get(1).doctorName()).isEqualTo("Jan Kowalski");
        assertThat(slots.get(1).clinicGroupId()).isNull();
    }

    @Test
    void emptyResponseGivesNoSlots() {
        assertThat(new TermsParser(JsonMapper.builder().build()).parse("{}")).isEmpty();
    }
}
