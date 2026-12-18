package com.hutsko.luxmedreservator.telegram;

import com.hutsko.luxmedreservator.config.TimeOfDay;
import com.hutsko.luxmedreservator.config.WatchSettings;
import com.hutsko.luxmedreservator.config.WatchState;
import com.hutsko.luxmedreservator.luxmed.Dictionary;
import com.hutsko.luxmedreservator.luxmed.LuxmedClient;
import com.hutsko.luxmedreservator.telegram.TelegramApi.Button;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Turns Telegram commands and button taps into settings changes. Pure logic (no HTTP), so it is unit-testable.
 * <p>
 * New users get a guided setup: service (browse categories or search) → clinics → doctors → time → dates → start.
 */
public class BotCommands {

    /** Kraków; the only city this bot is used for so far. */
    static final long DEFAULT_CITY_ID = 3;
    static final int PAGE_SIZE = 10;
    /** Categories bigger than this get an A-Z index first. */
    static final int LETTER_INDEX_THRESHOLD = 20;
    private static final int MAX_BUTTONS = 40;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    public record Reply(String text, List<List<Button>> keyboard) {
        static Reply text(String t) {
            return new Reply(t, List.of());
        }
    }

    /** Result of a button tap: a short toast, an optional new keyboard for the same message, an optional follow-up. */
    public record Tap(String toast, List<List<Button>> newKeyboard, Reply followUp) {}

    static final String WELCOME = """
            Hi! I watch LuxMed for visits that free up (when someone cancels) and book them for you.

            Tap the button below and I'll walk you through it: what kind of visit, where, with whom and when.""";

    static final String HELP = """
            What I can do:
            /setup - guided setup, step by step
            /status - what I'm watching now
            /service - browse services (or /service dermatolog to search)
            /clinics - choose clinics
            /doctors - choose doctors (or /doctors nowak to search)
            /time - morning / afternoon / evening
            /dates - how far ahead, e.g. /dates 14 or /dates 20.12 10.01
            /autobook - switch between booking for you and only alerting you
            /maxprice - highest price to book (0 = only visits covered by your package)
            /go - start watching   /stop - pause""";

    private final WatchState state;
    private final LuxmedClient luxmed;
    private final Supplier<String> lastCheck;

    public BotCommands(WatchState state, LuxmedClient luxmed, Supplier<String> lastCheck) {
        this.state = state;
        this.luxmed = luxmed;
        this.lastCheck = lastCheck;
    }

    // ---------------------------------------------------------------- text commands

    public Reply handle(String message) {
        String text = message.trim();
        String cmd = text.split("\\s+", 2)[0].toLowerCase(Locale.ROOT).replaceAll("@.*$", "");
        String arg = text.contains(" ") ? text.substring(text.indexOf(' ') + 1).trim() : "";
        return switch (cmd) {
            case "/start" -> new Reply(WELCOME, List.of(List.of(new Button("🔎 Set up a search", "setup"))));
            case "/help" -> Reply.text(HELP);
            case "/setup" -> serviceStep();
            case "/status" -> statusReply();
            case "/service" -> arg.isBlank() ? serviceStep() : searchServices(arg);
            case "/clinics" -> clinicStep();
            case "/doctors" -> doctorStep(arg);
            case "/time" -> timeStep();
            case "/dates" -> arg.isBlank() ? datesStep() : dates(arg);
            case "/autobook" -> autobook(arg);
            case "/maxprice" -> maxPrice(arg);
            case "/go" -> go();
            case "/stop" -> {
                state.update(s -> s.withActive(false));
                yield new Reply("Paused. Nothing will be booked until you start again.",
                        List.of(List.of(new Button("▶ Start watching", "go"))));
            }
            default -> text.startsWith("/")
                    ? Reply.text("I don't know that command.\n\n" + HELP)
                    // plain text: treat it as a service search, the most likely intent of a new user
                    : searchServices(text);
        };
    }

    // ---------------------------------------------------------------- button taps

    public Tap tap(String data) {
        String[] p = data.split(":");
        return switch (p[0]) {
            case "setup" -> new Tap(null, null, serviceStep());
            case "cat" -> new Tap(null, categoryKeyboard(Long.parseLong(p[1]), Integer.parseInt(p[2])), null);
            case "ltr" -> new Tap(null, letterKeyboard(Long.parseLong(p[1]), p[2], Integer.parseInt(p[3])), null);
            case "svc" -> {
                long id = Long.parseLong(p[1]);
                Dictionary.Service svc = luxmed.service(id).orElse(new Dictionary.Service(id, String.valueOf(id), false));
                state.update(s -> withCity(s).withService(svc.id(), svc.name(), svc.poz()));
                yield new Tap("✅ " + svc.name(), null, clinicStep());
            }
            case "fac" -> {
                WatchSettings s = state.update(x -> x.withFacilities(toggle(x.facilityIds(), p[1])));
                yield new Tap(s.facilityIds().isEmpty() ? "Any clinic" : "Clinics selected: " + s.facilityIds().size(),
                        clinicKeyboard(fd(s), s), null);
            }
            case "doc" -> {
                WatchSettings s = state.update(x -> x.withDoctors(toggle(x.doctorIds(), p[1])));
                yield new Tap(s.doctorIds().isEmpty() ? "Any doctor" : "Doctors selected: " + s.doctorIds().size(),
                        doctorKeyboard(doctorsFor(s, ""), s), null);
            }
            case "tod" -> {
                TimeOfDay t = TimeOfDay.valueOf(p[1]);
                state.update(x -> x.withTimeOfDay(t));
                yield new Tap(label(t), timeKeyboard(t), null);
            }
            case "nxt" -> new Tap(null, null, switch (p[1]) {
                case "doc" -> doctorStep("");
                case "time" -> timeStep();
                case "dates" -> datesStep();
                case "stop" -> handle("/stop");
                default -> statusReply();
            });
            case "dts" -> {
                int days = Integer.parseInt(p[1]);
                state.update(s -> s.withDates(null, null, days));
                yield new Tap("Next " + days + " days", null, summaryStep());
            }
            case "ab" -> {
                WatchSettings s = state.update(x -> x.withAutobook(!x.autobook(), x.maxPrice()));
                yield new Tap(s.autobook() ? "Auto-book ON" : "Alerts only", summaryKeyboard(s), null);
            }
            case "go" -> new Tap(null, null, go());
            default -> new Tap("?", null, null);
        };
    }

    // ---------------------------------------------------------------- wizard steps

    private Reply serviceStep() {
        return new Reply("""
                Step 1 of 5 - What kind of visit?
                Pick a category below, or just type a word (e.g. "dermatolog", "okulista", "USG").""",
                categoryKeyboard(-1, 0));
    }

    private Reply clinicStep() {
        WatchSettings s = state.get();
        if (!s.configured()) return serviceStep();
        var fd = fd(s);
        if (fd.facilities().isEmpty()) return doctorStep("");
        return new Reply("Step 2 of 5 - Where?\nTap the clinics that suit you (tap again to unselect). "
                + "Leave \"Any clinic\" if you don't mind. Then tap Next.", clinicKeyboard(fd, s));
    }

    private Reply doctorStep(String nameFilter) {
        WatchSettings s = state.get();
        if (!s.configured()) return serviceStep();
        List<Dictionary.Doctor> docs = doctorsFor(s, nameFilter);
        if (docs.isEmpty()) {
            return new Reply("No doctors match. Leave it as \"Any doctor\" or change the clinics.",
                    List.of(List.of(new Button("Next ➡", "nxt:time"))));
        }
        String more = docs.size() > MAX_BUTTONS ? "\n(" + docs.size() + " doctors - showing " + MAX_BUTTONS
                + ". Type /doctors <surname> to find one.)" : "";
        return new Reply("Step 3 of 5 - Which doctor?\nTap the doctors you want (tap again to unselect), "
                + "or keep \"Any doctor\". Then tap Next." + more, doctorKeyboard(docs, s));
    }

    private Reply timeStep() {
        return new Reply("Step 4 of 5 - What time of day suits you?", timeKeyboard(state.get().timeOfDay()));
    }

    private Reply datesStep() {
        return new Reply("Step 5 of 5 - How far ahead should I look?\n"
                + "(For exact dates type e.g. /dates 20.12 10.01)", List.of(
                List.of(new Button("7 days", "dts:7"), new Button("14 days", "dts:14")),
                List.of(new Button("30 days", "dts:30"), new Button("60 days", "dts:60"))));
    }

    private Reply summaryStep() {
        WatchSettings s = state.get();
        return new Reply("All set! Here is what I'll look for:\n\n" + describe(s)
                + "\n\nTap Start, and I'll message you here.", summaryKeyboard(s));
    }

    private static List<List<Button>> summaryKeyboard(WatchSettings s) {
        return List.of(
                List.of(new Button("▶ Start watching", "go")),
                List.of(new Button(s.autobook() ? "Switch to alerts only" : "Switch to auto-booking", "ab")),
                List.of(new Button("✏ Change something", "setup")));
    }

    private Reply statusReply() {
        WatchSettings s = state.get();
        if (!s.configured()) return new Reply("Nothing set up yet.", List.of(List.of(new Button("🔎 Set up a search", "setup"))));
        String head = s.active() ? "▶ WATCHING" : "⏸ PAUSED";
        List<List<Button>> kb = List.of(
                List.of(s.active() ? new Button("⏸ Pause", "nxt:stop") : new Button("▶ Start watching", "go")),
                List.of(new Button("✏ Change something", "setup")));
        return new Reply(head + "\n\n" + describe(s) + "\n\nLast check: " + lastCheck.get(), kb);
    }

    private Reply go() {
        WatchSettings s = state.get();
        if (!s.configured()) return serviceStep();
        state.update(x -> x.withActive(true));
        return Reply.text("▶ Watching now. I check every few minutes and will message you here"
                + (s.autobook() ? " as soon as I book something." : " when a visit frees up.")
                + "\nSend /status any time, /stop to pause.");
    }

    // ---------------------------------------------------------------- keyboards

    /** Lists a category's children (paged), or an A-Z index for very long lists. */
    List<List<Button>> categoryKeyboard(long categoryId, int page) {
        Dictionary.Node root = luxmed.serviceTree();
        Dictionary.Node node = categoryId == -1 ? root : root.findCategory(categoryId).orElse(root);
        List<List<Button>> kb = new ArrayList<>();
        if (node.children().size() > LETTER_INDEX_THRESHOLD && node.children().stream().allMatch(Dictionary.Node::leaf)) {
            TreeSet<String> letters = node.children().stream().map(n -> firstLetter(n.name()))
                    .collect(Collectors.toCollection(TreeSet::new));
            List<Button> row = new ArrayList<>();
            for (String l : letters) {
                row.add(new Button(l, "ltr:" + node.id() + ":" + l + ":0"));
                if (row.size() == 6) {
                    kb.add(row);
                    row = new ArrayList<>();
                }
            }
            if (!row.isEmpty()) kb.add(row);
        } else {
            addPage(kb, node.children(), page, p -> "cat:" + node.id() + ":" + p);
        }
        if (node.id() != -1) kb.add(List.of(new Button("⬅ All categories", "cat:-1:0")));
        return kb;
    }

    private List<List<Button>> letterKeyboard(long categoryId, String letter, int page) {
        Dictionary.Node node = luxmed.serviceTree().findCategory(categoryId).orElseThrow();
        List<Dictionary.Node> items = node.children().stream().filter(n -> firstLetter(n.name()).equals(letter)).toList();
        List<List<Button>> kb = new ArrayList<>();
        addPage(kb, items, page, p -> "ltr:" + categoryId + ":" + letter + ":" + p);
        kb.add(List.of(new Button("⬅ Letters", "cat:" + categoryId + ":0"), new Button("⬅ All categories", "cat:-1:0")));
        return kb;
    }

    private static void addPage(List<List<Button>> kb, List<Dictionary.Node> items, int page,
                                java.util.function.IntFunction<String> pageData) {
        int pages = Math.max(1, (items.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        int pg = Math.min(Math.max(page, 0), pages - 1);
        items.stream().skip((long) pg * PAGE_SIZE).limit(PAGE_SIZE).forEach(n -> kb.add(List.of(n.leaf()
                ? new Button(n.name(), "svc:" + n.id())
                : new Button("📂 " + n.name(), "cat:" + n.id() + ":0"))));
        if (pages > 1) {
            List<Button> nav = new ArrayList<>();
            if (pg > 0) nav.add(new Button("◀ Back", pageData.apply(pg - 1)));
            nav.add(new Button((pg + 1) + "/" + pages, pageData.apply(pg)));
            if (pg < pages - 1) nav.add(new Button("More ▶", pageData.apply(pg + 1)));
            kb.add(nav);
        }
    }

    static List<List<Button>> clinicKeyboard(Dictionary.FacilitiesAndDoctors fd, WatchSettings s) {
        List<List<Button>> kb = new ArrayList<>();
        kb.add(List.of(new Button((s.facilityIds().isEmpty() ? "✅ " : "") + "Any clinic", "fac:any")));
        fd.facilities().stream().limit(MAX_BUTTONS).forEach(f -> kb.add(List.of(
                new Button((s.facilityIds().contains(f.id()) ? "✅ " : "") + f.name(), "fac:" + f.id()))));
        kb.add(List.of(new Button("Next ➡", "nxt:doc")));
        return kb;
    }

    static List<List<Button>> doctorKeyboard(List<Dictionary.Doctor> docs, WatchSettings s) {
        List<List<Button>> kb = new ArrayList<>();
        kb.add(List.of(new Button((s.doctorIds().isEmpty() ? "✅ " : "") + "Any doctor", "doc:any")));
        docs.stream().limit(MAX_BUTTONS).forEach(d -> kb.add(List.of(
                new Button((s.doctorIds().contains(d.id()) ? "✅ " : "") + d.name(), "doc:" + d.id()))));
        kb.add(List.of(new Button("Next ➡", "nxt:time")));
        return kb;
    }

    private static List<List<Button>> timeKeyboard(TimeOfDay current) {
        List<List<Button>> kb = new ArrayList<>();
        for (TimeOfDay t : TimeOfDay.values()) {
            kb.add(List.of(new Button((t == current ? "✅ " : "") + label(t), "tod:" + t.name())));
        }
        kb.add(List.of(new Button("Next ➡", "nxt:dates")));
        return kb;
    }

    // ---------------------------------------------------------------- other commands

    private Reply searchServices(String query) {
        String q = fold(query);
        List<Dictionary.Service> found = luxmed.serviceList().stream()
                .filter(s -> fold(s.name()).contains(q) || String.valueOf(s.id()).equals(query))
                .limit(15)
                .toList();
        if (found.isEmpty()) {
            return new Reply("I couldn't find \"" + query + "\". Try a shorter word in Polish (e.g. \"derma\"), "
                    + "or browse:", categoryKeyboard(-1, 0));
        }
        List<List<Button>> kb = new ArrayList<>(found.stream().map(s -> List.of(new Button(s.name(), "svc:" + s.id()))).toList());
        kb.add(List.of(new Button("📂 Browse all categories", "cat:-1:0")));
        return new Reply("Which one did you mean?", kb);
    }

    private Reply dates(String arg) {
        LocalDate today = LocalDate.now();
        String[] p = arg.trim().split("\\s+");
        try {
            if (p[0].equalsIgnoreCase("any")) {
                state.update(s -> s.withDates(null, null, 30));
                return Reply.text("Dates: any day in the next 30 days.");
            }
            if (p.length == 1 && p[0].matches("\\d{1,3}")) {
                int days = Integer.parseInt(p[0]);
                state.update(s -> s.withDates(null, null, days));
                return Reply.text("Dates: the next " + days + " days.");
            }
            LocalDate from = parseDate(p[0], today);
            LocalDate to = p.length > 1 ? parseDate(p[1], today) : from;
            if (to.isBefore(from)) return Reply.text("The end date is before the start date.");
            state.update(s -> s.withDates(from, to, s.daysAhead()));
            return Reply.text("Dates: " + from.format(DAY) + " - " + to.format(DAY));
        } catch (DateTimeParseException | NumberFormatException e) {
            return Reply.text("Try /dates 14 (next 14 days), /dates 20.12 10.01 or /dates any");
        }
    }

    /** Accepts 2026-12-20, 20.12.2026 or 20.12 (next occurrence). */
    static LocalDate parseDate(String s, LocalDate today) {
        if (s.matches("\\d{4}-\\d{2}-\\d{2}")) return LocalDate.parse(s);
        if (s.matches("\\d{1,2}\\.\\d{1,2}\\.\\d{4}")) return LocalDate.parse(s, DateTimeFormatter.ofPattern("d.M.yyyy"));
        if (s.matches("\\d{1,2}\\.\\d{1,2}")) {
            LocalDate d = LocalDate.parse(s + "." + today.getYear(), DateTimeFormatter.ofPattern("d.M.yyyy"));
            return d.isBefore(today) ? d.plusYears(1) : d;
        }
        throw new DateTimeParseException("bad date", s, 0);
    }

    private Reply autobook(String arg) {
        boolean on = switch (arg.toLowerCase(Locale.ROOT)) {
            case "on", "yes", "true", "1" -> true;
            case "off", "no", "false", "0" -> false;
            default -> !state.get().autobook();
        };
        WatchSettings s = state.update(x -> x.withAutobook(on, x.maxPrice()));
        return Reply.text(on ? "Auto-booking ON: I'll book the first matching visit (up to " + s.maxPrice().toPlainString()
                + " PLN) and tell you." : "Alerts only: I'll message you about free visits, you book them yourself.");
    }

    private Reply maxPrice(String arg) {
        try {
            BigDecimal price = new BigDecimal(arg.replace(',', '.'));
            if (price.signum() < 0) throw new NumberFormatException();
            state.update(x -> x.withAutobook(x.autobook(), price));
            return Reply.text("I'll only book visits costing up to " + price.toPlainString() + " PLN.");
        } catch (NumberFormatException e) {
            return Reply.text("Send e.g. /maxprice 0 (only visits covered by your package) or /maxprice 200");
        }
    }

    // ---------------------------------------------------------------- helpers

    String describe(WatchSettings s) {
        LocalDate today = LocalDate.now();
        String clinics = "any";
        String doctors = "any";
        if (s.configured() && (!s.facilityIds().isEmpty() || !s.doctorIds().isEmpty())) {
            var fd = fd(s);
            clinics = s.facilityIds().isEmpty() ? "any" : fd.facilities().stream()
                    .filter(f -> s.facilityIds().contains(f.id())).map(Dictionary.Facility::name).collect(Collectors.joining(", "));
            doctors = s.doctorIds().isEmpty() ? "any" : fd.doctors().stream()
                    .filter(d -> s.doctorIds().contains(d.id())).map(Dictionary.Doctor::name).collect(Collectors.joining(", "));
        }
        return "🩺 " + (s.serviceName() != null ? s.serviceName() : "service " + s.serviceVariantId())
                + "\n🏥 Clinics: " + clinics
                + "\n👩‍⚕️ Doctors: " + doctors
                + "\n📅 " + s.effectiveDateFrom(today).format(DAY) + " - " + s.effectiveDateTo(today).format(DAY)
                + "\n🕘 " + label(s.timeOfDay())
                + "\n" + (s.autobook()
                ? "🤖 Auto-booking ON (max " + s.maxPrice().toPlainString() + " PLN)"
                : "🔔 Alerts only");
    }

    private Dictionary.FacilitiesAndDoctors fd(WatchSettings s) {
        return luxmed.facilitiesAndDoctorsList(s.cityId(), s.serviceVariantId());
    }

    private List<Dictionary.Doctor> doctorsFor(WatchSettings s, String nameFilter) {
        String q = fold(nameFilter);
        return fd(s).doctors().stream()
                .filter(d -> s.facilityIds().isEmpty() || d.facilityIds().stream().anyMatch(s.facilityIds()::contains))
                .filter(d -> q.isEmpty() || fold(d.name()).contains(q))
                .toList();
    }

    static String label(TimeOfDay t) {
        return switch (t) {
            case ANY -> "Any time";
            case MORNING -> "Morning (before 12:00)";
            case AFTERNOON -> "Afternoon (12:00-16:00)";
            case EVENING -> "Evening (after 16:00)";
        };
    }

    private static WatchSettings withCity(WatchSettings s) {
        if (s.cityId() != null) return s;
        return new WatchSettings(DEFAULT_CITY_ID, s.serviceVariantId(), s.serviceName(), s.servicePoz(), s.facilityIds(),
                s.doctorIds(), s.dateFrom(), s.dateTo(), s.daysAhead(), s.timeOfDay(), s.autobook(), s.maxPrice(), s.active());
    }

    static List<Long> toggle(List<Long> current, String value) {
        if (value.equals("any")) return List.of();
        long id = Long.parseLong(value);
        List<Long> out = new ArrayList<>(current);
        if (!out.remove(id)) out.add(id);
        return out;
    }

    static String firstLetter(String name) {
        String f = fold(name);
        return f.isEmpty() ? "#" : f.substring(0, 1).toUpperCase(Locale.ROOT);
    }

    /** Lower-case without Polish diacritics, so "dermatolog" matches "Dermatolog" and "zab" matches "ząb". */
    static String fold(String s) {
        return Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").replace('ł', 'l').replace('Ł', 'L')
                .toLowerCase(Locale.ROOT).trim();
    }
}
