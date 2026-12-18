package com.hutsko.luxmedreservator.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * Holds the current {@link WatchSettings}. Telegram changes are saved to DATA_DIR/watch.json and win over .env
 * on the next start; delete that file to go back to the .env values.
 */
@Component
public class WatchState {

    private static final Logger log = LoggerFactory.getLogger(WatchState.class);

    private final AtomicReference<WatchSettings> current = new AtomicReference<>();
    private final List<Consumer<WatchSettings>> listeners = new CopyOnWriteArrayList<>();
    private final Path file;
    private final ObjectMapper mapper;

    public WatchState(WatchProperties watch, AutobookProperties autobook, LuxmedProperties luxmed, ObjectMapper mapper) {
        this.mapper = mapper;
        this.file = Path.of(luxmed.dataDir(), "watch.json");
        current.set(load().orElseGet(() -> WatchSettings.from(watch, autobook)));
    }

    private java.util.Optional<WatchSettings> load() {
        if (!Files.exists(file)) return java.util.Optional.empty();
        try {
            WatchSettings s = mapper.readValue(file.toFile(), WatchSettings.class);
            log.info("Using settings saved from Telegram ({}). Delete it to use .env values again.", file);
            return java.util.Optional.of(s);
        } catch (Exception e) {
            log.warn("Ignoring unreadable {}: {}", file, e.getMessage());
            return java.util.Optional.empty();
        }
    }

    public WatchSettings get() {
        return current.get();
    }

    public WatchSettings update(UnaryOperator<WatchSettings> change) {
        WatchSettings updated = current.updateAndGet(change);
        save(updated);
        listeners.forEach(l -> l.accept(updated));
        return updated;
    }

    public void onChange(Consumer<WatchSettings> listener) {
        listeners.add(listener);
    }

    private void save(WatchSettings s) {
        try {
            Files.createDirectories(file.getParent());
            mapper.writeValue(file.toFile(), s);
        } catch (Exception e) {
            log.warn("Could not save settings: {}", e.getMessage());
        }
    }
}
