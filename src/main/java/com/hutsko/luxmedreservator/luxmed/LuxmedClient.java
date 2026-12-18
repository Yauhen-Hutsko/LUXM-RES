package com.hutsko.luxmedreservator.luxmed;

import com.hutsko.luxmedreservator.config.LuxmedProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Client for the (undocumented) LuxMed Patient Portal JSON API — the same calls the web UI makes,
 * mapped from a browser capture (see docs/luxmed-api.md).
 * <p>
 * Session = cookies (persisted, so a trusted device survives restarts) + an anti-forgery token
 * sent as the {@code xsrf-token} header.
 */
@Component
public class LuxmedClient {

    private static final Logger log = LoggerFactory.getLogger(LuxmedClient.class);
    private static final String USER_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    /** Observed for an untrusted device that must confirm a code. */
    private static final int DEVICE_STATUS_UNTRUSTED = 2;
    /** Code delivery channel the web UI used (e-mail). */
    private static final int MFA_TOKEN_TYPE_EMAIL = 2;

    private final LuxmedProperties props;
    private final ObjectMapper mapper;
    private final TermsParser termsParser;
    private final PersistentCookieStore cookies;
    private final RestClient http;
    private volatile boolean loggedIn;
    private volatile String xsrfToken;

    public LuxmedClient(LuxmedProperties props, RestClient.Builder builder, ObjectMapper mapper) {
        this.props = props;
        this.mapper = mapper;
        this.termsParser = new TermsParser(mapper);
        this.cookies = new PersistentCookieStore(Path.of(props.dataDir(), "cookies.json"), mapper);
        HttpClient jdk = HttpClient.newBuilder()
                .cookieHandler(new CookieManager(cookies, CookiePolicy.ACCEPT_ALL))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(15))
                .build();
        this.http = builder.clone()
                .baseUrl(props.baseUrl())
                .requestFactory(new JdkClientHttpRequestFactory(jdk))
                .defaultHeader(HttpHeaders.USER_AGENT, USER_AGENT)
                .defaultHeader(HttpHeaders.ACCEPT, "application/json, text/plain, */*")
                .defaultHeader(HttpHeaders.ACCEPT_LANGUAGE, "pl-PL,pl;q=0.9,en;q=0.8")
                .defaultHeader("X-Requested-With", "XMLHttpRequest")
                .defaultHeader(HttpHeaders.ORIGIN, "https://portalpacjenta.luxmed.pl")
                .defaultHeader(HttpHeaders.REFERER, "https://portalpacjenta.luxmed.pl/PatientPortal/NewPortal/Page/Reservation")
                .build();
    }

    public boolean isLoggedIn() {
        return loggedIn;
    }

    public void logout() {
        loggedIn = false;
        xsrfToken = null;
    }

    /** Non-interactive login: fails with {@link MfaRequiredException} when LuxMed wants a code. */
    public void login() {
        login(null);
    }

    /**
     * Logs in. When LuxMed asks for a one-time code and {@code codeSupplier} is given, requests the code
     * (sent by e-mail) and confirms this machine as a trusted device.
     */
    public synchronized void login(Supplier<String> codeSupplier) {
        log.info("Logging in to LuxMed as {}", props.login());
        JsonNode body = call(() -> http.post()
                .uri("/Account/LogIn")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("login", props.login(), "password", props.password()))
                .retrieve()
                .onStatus(HttpStatusCode::isError, (req, res) -> {
                    throw new LuxmedException("Login rejected: HTTP " + res.getStatusCode().value(), true);
                })
                .body(JsonNode.class));
        if (body == null || !body.path("succeded").asBoolean(true) || body.path("token").asString("").isBlank()) {
            String err = body == null ? "empty response" : body.path("errorMessage").asString("no token");
            throw new LuxmedException("Login failed: " + err + " (wrong credentials, captcha or account locked?)", true);
        }

        JsonNode device = getJson(uri -> uri.path("/NewPortal/mfa/GetAnonymousDeviceStatus").build());
        int status = device.path("deviceStatus").asInt(-1);
        log.info("Device status: {} (codeAuthorizationEnabled={})", status, device.path("codeAuthorizationEnabled").asBoolean());
        if (status == DEVICE_STATUS_UNTRUSTED) {
            if (codeSupplier == null) {
                throw new MfaRequiredException();
            }
            confirmTrustedDevice(codeSupplier);
        }
        cookies.save();
        loggedIn = true;
        refreshXsrfToken();
        log.info("Logged in");
    }

    private void confirmTrustedDevice(Supplier<String> codeSupplier) {
        JsonNode session = call(() -> http.post()
                .uri("/NewPortal/mfa/AddTrustedDevice")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("tokenType", MFA_TOKEN_TYPE_EMAIL, "deviceName", props.deviceName()))
                .retrieve()
                .body(JsonNode.class));
        String sessionId = session == null ? null : session.path("sessionId").asString(null);
        if (sessionId == null) {
            throw new LuxmedException("LuxMed did not start the code check: " + session, true);
        }
        String code = codeSupplier.get();
        JsonNode result = call(() -> http.post()
                .uri("/NewPortal/mfa/ConfirmTrustedDevice")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("sessionId", sessionId, "code", code.trim()))
                .retrieve()
                .body(JsonNode.class));
        if (result == null || !result.path("errorCode").isNull()) {
            throw new LuxmedException("Code rejected: " + (result == null ? "empty response" : result.path("errorCode")), true);
        }
        log.info("This machine is now a trusted device ({})", props.deviceName());
    }

    private void refreshXsrfToken() {
        JsonNode t = getJson(uri -> uri.path("/NewPortal/security/getforgerytoken").build());
        xsrfToken = t.path("token").asString(null);
    }

    public List<Slot> searchSlots(SearchQuery q) {
        ensureLoggedIn();
        String json = get(uri -> {
            UriBuilder b = uri.path("/NewPortal/terms/index")
                    .queryParam("searchPlace.id", q.cityId())
                    .queryParam("searchPlace.type", 0)
                    .queryParam("serviceVariantId", q.serviceVariantId())
                    .queryParam("languageId", 10)
                    .queryParam("searchDateFrom", q.dateFrom().format(DateTimeFormatter.ISO_LOCAL_DATE))
                    .queryParam("searchDateTo", q.dateTo().format(DateTimeFormatter.ISO_LOCAL_DATE))
                    .queryParam("searchDatePreset", Math.max(1, q.dateTo().toEpochDay() - q.dateFrom().toEpochDay() + 1))
                    .queryParam("processId", UUID.randomUUID())
                    .queryParam("nextSearch", false)
                    .queryParam("searchByMedicalSpecialist", false)
                    .queryParam("delocalized", false);
            q.facilityIds().forEach(id -> b.queryParam("facilitiesIds", id));
            q.doctorIds().forEach(id -> b.queryParam("doctorsIds", id));
            return b.build();
        });
        return termsParser.parse(json);
    }

    /** Holds a slot for a short time. Nothing is booked until the reservation is confirmed. */
    public LockResult lockTerm(Slot slot, long serviceVariantId, String serviceVariantName, boolean poz) {
        ensureLoggedIn();
        var body = LockTermRequest.build(mapper, slot, serviceVariantId, serviceVariantName, poz);
        String raw = post("/NewPortal/Reservation/LockTerm", body);
        return parseLockResult(mapper.readTree(raw));
    }

    static LockResult parseLockResult(JsonNode root) {
        JsonNode value = root.path("value");
        BigDecimal price = BigDecimal.ZERO;
        JsonNode valuation = null;
        for (JsonNode v : value.path("valuations")) {
            if (valuation == null) valuation = v;
            BigDecimal p = v.path("price").isNumber() ? v.path("price").decimalValue() : BigDecimal.ZERO;
            if (p.compareTo(price) > 0) price = p;
        }
        List<String> errors = new ArrayList<>();
        for (JsonNode e : root.path("errors")) errors.add(e.toString());
        JsonNode conflict = value.path("conflictedVisit");
        boolean conflicted = !conflict.isMissingNode() && !conflict.isNull();
        return new LockResult(value.path("temporaryReservationId").asLong(0), price, valuation, conflicted, errors);
    }

    /** Turns a locked slot into a real booking. Returns the reservation id. */
    public long confirm(Slot slot, long serviceVariantId, LockResult lock) {
        ensureLoggedIn();
        var body = ConfirmRequest.build(mapper, slot, serviceVariantId, lock);
        JsonNode root = mapper.readTree(post("/NewPortal/Reservation/Confirm", body));
        if (root.path("hasErrors").asBoolean(false) || !root.path("errors").isEmpty()) {
            throw new LuxmedException("Booking not confirmed: " + root.path("errors"), false);
        }
        long id = root.path("value").path("reservationId").asLong(0);
        if (id == 0) {
            throw new LuxmedException("Booking response has no reservation id", false);
        }
        return id;
    }

    /** Gives a locked slot back. */
    public void releaseTerm(long temporaryReservationId) {
        ensureLoggedIn();
        call(() -> http.post()
                .uri(uri -> uri.path("/NewPortal/Reservation/ReleaseTerm")
                        .queryParam("reservationId", temporaryReservationId).build())
                .headers(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of())
                .retrieve()
                .toBodilessEntity());
    }

    /** Dictionary helpers, used to discover the ids that go into .env. */
    public String cities() {
        ensureLoggedIn();
        return get(uri -> uri.path("/NewPortal/Dictionary/cities").build());
    }

    public String services() {
        return cached("services", () -> {
            ensureLoggedIn();
            return get(uri -> uri.path("/NewPortal/Dictionary/serviceVariantsGroups").build());
        });
    }

    public String facilitiesAndDoctors(long cityId, long serviceVariantId) {
        return cached("fd:" + cityId + ":" + serviceVariantId, () -> {
            ensureLoggedIn();
            return get(uri -> uri.path("/NewPortal/Dictionary/facilitiesAndDoctors")
                    .queryParam("cityId", cityId)
                    .queryParam("serviceVariantId", serviceVariantId)
                    .build());
        });
    }

    /** Dictionaries rarely change; caching them keeps bot menus fast and the request count low. */
    private record CacheEntry(String value, java.time.Instant expires) {}

    private final Map<String, CacheEntry> cache = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Duration CACHE_TTL = Duration.ofHours(6);

    private String cached(String key, Supplier<String> loader) {
        CacheEntry e = cache.get(key);
        if (e != null && e.expires().isAfter(java.time.Instant.now())) return e.value();
        String value = loader.get();
        cache.put(key, new CacheEntry(value, java.time.Instant.now().plus(CACHE_TTL)));
        return value;
    }

    public Dictionary.Node serviceTree() {
        return Dictionary.tree(mapper.readTree(services()));
    }

    /** All bookable services (leaves of the service tree). */
    public List<Dictionary.Service> serviceList() {
        return Dictionary.services(mapper.readTree(services()));
    }

    public Dictionary.FacilitiesAndDoctors facilitiesAndDoctorsList(long cityId, long serviceVariantId) {
        return Dictionary.facilitiesAndDoctors(mapper.readTree(facilitiesAndDoctors(cityId, serviceVariantId)));
    }

    /** Looks up a service by id (its name and POZ flag are needed for LockTerm). */
    public java.util.Optional<Dictionary.Service> service(long serviceVariantId) {
        return serviceList().stream().filter(s -> s.id() == serviceVariantId).findFirst();
    }

    private synchronized void ensureLoggedIn() {
        if (!loggedIn) {
            login();
        }
    }

    private Consumer<HttpHeaders> xsrf() {
        return h -> {
            if (xsrfToken != null) h.set("xsrf-token", xsrfToken);
        };
    }

    private JsonNode getJson(Function<UriBuilder, URI> uri) {
        return mapper.readTree(get(uri));
    }

    private String get(Function<UriBuilder, URI> uri) {
        return call(() -> http.get()
                .uri(uri)
                .headers(xsrf())
                .retrieve()
                .onStatus(s -> s.value() == 401 || s.value() == 403, (req, res) -> {
                    logout();
                    throw new LuxmedException("Session rejected: HTTP " + res.getStatusCode().value(), true);
                })
                .onStatus(HttpStatusCode::isError, (req, res) -> {
                    throw new LuxmedException("LuxMed error: HTTP " + res.getStatusCode().value(), false);
                })
                .body(String.class));
    }

    private String post(String path, Object body) {
        return call(() -> http.post()
                .uri(path)
                .headers(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .onStatus(s -> s.value() == 401 || s.value() == 403, (req, res) -> {
                    logout();
                    throw new LuxmedException("Session rejected: HTTP " + res.getStatusCode().value(), true);
                })
                .onStatus(HttpStatusCode::isError, (req, res) -> {
                    throw new LuxmedException("LuxMed error: HTTP " + res.getStatusCode().value(), false);
                })
                .body(String.class));
    }

    private static <T> T call(Supplier<T> request) {
        try {
            return request.get();
        } catch (RestClientException e) {
            throw new LuxmedException("LuxMed request failed: " + e.getMessage(), e);
        }
    }
}
