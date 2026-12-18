package com.hutsko.luxmedreservator.luxmed;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.CookieManager;
import java.net.CookieStore;
import java.net.HttpCookie;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;

/**
 * Cookie store that survives restarts. LuxMed remembers a "trusted device" (MFA passed) via cookies,
 * so keeping them means the e-mail/SMS code is needed only once per laptop.
 */
public class PersistentCookieStore implements CookieStore {

    private static final Logger log = LoggerFactory.getLogger(PersistentCookieStore.class);
    private static final URI LUXMED = URI.create("https://portalpacjenta.luxmed.pl/");

    record Stored(String name, String value, String domain, String path, long maxAge, boolean secure, boolean httpOnly) {
    }

    private final CookieStore delegate = new CookieManager().getCookieStore();
    private final Path file;
    private final ObjectMapper mapper;

    public PersistentCookieStore(Path file, ObjectMapper mapper) {
        this.file = file;
        this.mapper = mapper;
        load();
    }

    private void load() {
        if (!Files.exists(file)) return;
        try {
            Stored[] stored = mapper.readValue(file.toFile(), Stored[].class);
            for (Stored s : stored) {
                HttpCookie c = new HttpCookie(s.name(), s.value());
                c.setDomain(s.domain());
                c.setPath(s.path());
                c.setMaxAge(s.maxAge());
                c.setSecure(s.secure());
                c.setHttpOnly(s.httpOnly());
                c.setVersion(0);
                delegate.add(LUXMED, c);
            }
            log.info("Loaded {} saved cookies from {}", stored.length, file);
        } catch (Exception e) {
            log.warn("Could not read saved cookies ({}), starting fresh", e.getMessage());
        }
    }

    public synchronized void save() {
        List<Stored> out = new ArrayList<>();
        for (HttpCookie c : delegate.getCookies()) {
            out.add(new Stored(c.getName(), c.getValue(), c.getDomain(), c.getPath(), c.getMaxAge(), c.getSecure(), c.isHttpOnly()));
        }
        try {
            Files.createDirectories(file.getParent());
            mapper.writeValue(file.toFile(), out);
            try {
                Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
            } catch (UnsupportedOperationException | IOException ignored) {
                // non-POSIX file system
            }
        } catch (Exception e) {
            log.warn("Could not save cookies: {}", e.getMessage());
        }
    }

    public synchronized void clearSession() {
        delegate.removeAll();
    }

    @Override public synchronized void add(URI uri, HttpCookie cookie) { delegate.add(uri, cookie); }
    @Override public synchronized List<HttpCookie> get(URI uri) { return delegate.get(uri); }
    @Override public synchronized List<HttpCookie> getCookies() { return delegate.getCookies(); }
    @Override public synchronized List<URI> getURIs() { return delegate.getURIs(); }
    @Override public synchronized boolean remove(URI uri, HttpCookie cookie) { return delegate.remove(uri, cookie); }
    @Override public synchronized boolean removeAll() { return delegate.removeAll(); }
}
