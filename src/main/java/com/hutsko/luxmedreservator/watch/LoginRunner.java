package com.hutsko.luxmedreservator.watch;

import com.hutsko.luxmedreservator.luxmed.LuxmedClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * APP_MODE=login: one-time interactive login. If LuxMed sends a code (e-mail), type it in the terminal;
 * the trusted-device cookies are saved to DATA_DIR so the watcher can log in on its own afterwards.
 */
@Component
@ConditionalOnProperty(name = "app.mode", havingValue = "login")
public class LoginRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(LoginRunner.class);

    private final LuxmedClient luxmed;

    public LoginRunner(LuxmedClient luxmed) {
        this.luxmed = luxmed;
    }

    @Override
    public void run(ApplicationArguments args) {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        luxmed.login(() -> {
            System.out.print("\nLuxMed sent you a one-time code (check e-mail). Enter it here: ");
            System.out.flush();
            try {
                String line = in.readLine();
                if (line == null) throw new IllegalStateException("No input - run with: docker compose run --rm -it ...");
                return line;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        log.info("Login OK. Cookies saved - now start the watcher with: docker compose up -d");
    }
}
