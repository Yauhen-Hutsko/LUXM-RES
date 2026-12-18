package com.hutsko.luxmedreservator.luxmed;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class DictionaryTest {

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void flattensServiceTreeToLeaves() {
        var services = Dictionary.services(mapper.readTree("""
                [{"id":15,"name":"Konsultacje","children":[
                   {"id":12338,"name":"Centrum Leczenia Infekcji","children":[],"isPoz":false},
                   {"id":9158,"name":"Konsultacja internisty","children":[],"isPoz":true}]}]
                """));
        assertThat(services).extracting(Dictionary.Service::id).containsExactly(12338L, 9158L);
        assertThat(services.get(1).poz()).isTrue();
    }

    @Test
    void parsesFacilitiesAndDoctors() {
        var fd = Dictionary.facilitiesAndDoctors(mapper.readTree("""
                {"facilities":[{"id":353,"name":"ul. Lublańska 34"}],
                 "doctors":[{"id":92494,"academicTitle":"lek.","firstName":"AGNIESZKA","lastName":"KOWALSKA-NOWAK","facilityGroupIds":[353]}]}
                """));
        assertThat(fd.facilities()).hasSize(1);
        assertThat(fd.doctors().getFirst().name()).isEqualTo("lek. Agnieszka Kowalska-Nowak");
        assertThat(fd.doctors().getFirst().facilityIds()).containsExactly(353L);
    }
}
