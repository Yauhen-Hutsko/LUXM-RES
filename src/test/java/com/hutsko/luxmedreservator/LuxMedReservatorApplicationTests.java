package com.hutsko.luxmedreservator;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
        "LUXMED_LOGIN=test@example.com",
        "LUXMED_PASSWORD=secret",
        "spring.config.import=",
})
class LuxMedReservatorApplicationTests {

    @Test
    void contextLoads() {
        // watch ids are not set, so the watcher logs an error and does not poll
    }
}
