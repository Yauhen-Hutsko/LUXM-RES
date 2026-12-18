package com.hutsko.luxmedreservator.watch;

import com.hutsko.luxmedreservator.config.WatchState;
import com.hutsko.luxmedreservator.luxmed.LuxmedClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * APP_MODE=dictionary: logs in, prints the ids needed for .env and exits.
 * With WATCH_CITY_ID + WATCH_SERVICE_VARIANT_ID set it also prints the clinics and doctors for them.
 */
@Component
@ConditionalOnProperty(name = "app.mode", havingValue = "dictionary")
public class DictionaryRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DictionaryRunner.class);

    private final LuxmedClient luxmed;
    private final WatchState state;

    public DictionaryRunner(LuxmedClient luxmed, WatchState state) {
        this.luxmed = luxmed;
        this.state = state;
    }

    @Override
    public void run(ApplicationArguments args) {
        log.info("CITIES:\n{}", luxmed.cities());
        log.info("SERVICES:\n{}", luxmed.services());
        var watch = state.get();
        if (watch.configured()) {
            log.info("CLINICS AND DOCTORS:\n{}", luxmed.facilitiesAndDoctors(watch.cityId(), watch.serviceVariantId()));
        } else {
            log.info("Set WATCH_CITY_ID and WATCH_SERVICE_VARIANT_ID and run again to list clinics and doctors.");
        }
    }
}
