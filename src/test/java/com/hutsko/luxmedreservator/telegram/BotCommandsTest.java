package com.hutsko.luxmedreservator.telegram;

import com.hutsko.luxmedreservator.config.AutobookProperties;
import com.hutsko.luxmedreservator.config.LuxmedProperties;
import com.hutsko.luxmedreservator.config.TimeOfDay;
import com.hutsko.luxmedreservator.config.WatchProperties;
import com.hutsko.luxmedreservator.config.WatchState;
import com.hutsko.luxmedreservator.luxmed.Dictionary;
import com.hutsko.luxmedreservator.luxmed.Dictionary.Node;
import com.hutsko.luxmedreservator.luxmed.LuxmedClient;
import com.hutsko.luxmedreservator.telegram.TelegramApi.Button;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BotCommandsTest {

    @TempDir
    Path dir;

    private final LuxmedClient luxmed = mock(LuxmedClient.class);
    private WatchState state;
    private BotCommands bot;

    private WatchState newState() {
        return new WatchState(
                new WatchProperties(null, null, null, null, null, null, null, null, null, null),
                new AutobookProperties(true, BigDecimal.ZERO),
                new LuxmedProperties("u", "p", null, dir.toString(), null),
                JsonMapper.builder().findAndAddModules().build());
    }

    @BeforeEach
    void setUp() {
        state = newState();
        bot = new BotCommands(state, luxmed, () -> "just now");

        // "Konsultacje" has many leaves -> A-Z index; "Badania" has sub-categories
        List<Node> consults = new ArrayList<>(List.of(
                leaf(1, "Konsultacja dermatologa", false),
                leaf(2, "Konsultacja internisty", true),
                leaf(3, "Leczenie zębów", false)));
        IntStream.range(0, 25).forEach(i -> consults.add(leaf(100 + i, "Okulista " + i, false)));
        Node usg = new Node(7, "Ultrasonografia (USG)", false, List.of(leaf(50, "USG brzucha", false)));
        Node tree = new Node(-1, "All", false, List.of(
                new Node(15, "Konsultacje", false, consults),
                new Node(16, "Badania", false, List.of(usg))));
        when(luxmed.serviceTree()).thenReturn(tree);
        when(luxmed.serviceList()).thenReturn(consults.stream().map(Node::asService).toList());
        when(luxmed.service(2L)).thenReturn(Optional.of(new Dictionary.Service(2, "Konsultacja internisty", true)));
        when(luxmed.facilitiesAndDoctorsList(3L, 2L)).thenReturn(new Dictionary.FacilitiesAndDoctors(
                List.of(new Dictionary.Facility(353, "ul. Lublańska 34"), new Dictionary.Facility(400, "Galeria")),
                List.of(new Dictionary.Doctor(11, "lek. Anna Nowak", List.of(353L)),
                        new Dictionary.Doctor(12, "lek. Jan Kowal", List.of(400L)))));
    }

    private static Node leaf(long id, String name, boolean poz) {
        return new Node(id, name, poz, List.of());
    }

    private static List<String> labels(List<List<Button>> kb) {
        return kb.stream().flatMap(List::stream).map(Button::text).toList();
    }

    @Test
    void startOffersGuidedSetup() {
        var r = bot.handle("/start");
        assertThat(r.text()).contains("walk you through");
        assertThat(r.keyboard().getFirst().getFirst().data()).isEqualTo("setup");
        assertThat(bot.tap("setup").followUp().text()).contains("Step 1 of 5");
    }

    @Test
    void browseCategoriesLettersAndSubcategories() {
        var top = bot.handle("/service").keyboard();
        assertThat(labels(top)).containsExactly("📂 Konsultacje", "📂 Badania");

        // big category -> A-Z index
        var letters = bot.tap("cat:15:0").newKeyboard();
        assertThat(labels(letters)).contains("K", "L", "O", "⬅ All categories");
        // letter O has 25 items -> paged by 10
        var o1 = bot.tap("ltr:15:O:0").newKeyboard();
        assertThat(labels(o1)).contains("Okulista 0", "1/3", "More ▶").doesNotContain("◀ Back");
        var o3 = bot.tap("ltr:15:O:2").newKeyboard();
        assertThat(labels(o3)).contains("3/3", "◀ Back");
        // "Leczenie zębów" sits under L
        assertThat(labels(bot.tap("ltr:15:L:0").newKeyboard())).contains("Leczenie zębów");

        // small category with sub-categories -> folders
        assertThat(labels(bot.tap("cat:16:0").newKeyboard())).contains("📂 Ultrasonografia (USG)");
        assertThat(labels(bot.tap("cat:7:0").newKeyboard())).contains("USG brzucha");
    }

    @Test
    void plainTextSearchesServicesIgnoringCaseAndPolishLetters() {
        assertThat(labels(bot.handle("ZEB").keyboard())).contains("Leczenie zębów");
        assertThat(labels(bot.handle("/service konsultacja").keyboard()))
                .contains("Konsultacja dermatologa", "Konsultacja internisty", "📂 Browse all categories");
        assertThat(bot.handle("xyz").text()).contains("couldn't find");
    }

    @Test
    void fullWizard() {
        assertThat(bot.handle("/go").text()).contains("Step 1 of 5"); // nothing chosen yet

        var afterService = bot.tap("svc:2");
        assertThat(state.get().cityId()).isEqualTo(3L);
        assertThat(state.get().servicePoz()).isTrue();
        assertThat(afterService.followUp().text()).contains("Step 2 of 5");

        var clinicTap = bot.tap("fac:353");
        assertThat(state.get().facilityIds()).containsExactly(353L);
        assertThat(labels(clinicTap.newKeyboard())).contains("✅ ul. Lublańska 34", "Next ➡");

        var doctors = bot.tap("nxt:doc").followUp();
        assertThat(doctors.text()).contains("Step 3 of 5");
        assertThat(labels(doctors.keyboard())).containsExactly("✅ Any doctor", "lek. Anna Nowak", "Next ➡");
        assertThat(labels(bot.tap("doc:11").newKeyboard())).contains("✅ lek. Anna Nowak");

        assertThat(bot.tap("nxt:time").followUp().text()).contains("Step 4 of 5");
        bot.tap("tod:EVENING");
        assertThat(state.get().timeOfDay()).isEqualTo(TimeOfDay.EVENING);

        assertThat(bot.tap("nxt:dates").followUp().text()).contains("Step 5 of 5");
        var summary = bot.tap("dts:14").followUp();
        assertThat(summary.text()).contains("Konsultacja internisty", "ul. Lublańska 34", "lek. Anna Nowak", "Evening");
        assertThat(state.get().daysAhead()).isEqualTo(14);

        bot.tap("ab");
        assertThat(state.get().autobook()).isFalse();

        assertThat(bot.tap("go").followUp().text()).contains("Watching now");
        assertThat(state.get().active()).isTrue();
        assertThat(bot.handle("/status").text()).contains("WATCHING", "just now");
        bot.handle("/stop");
        assertThat(state.get().active()).isFalse();
    }

    @Test
    void datesAndPriceCommands() {
        assertThat(bot.handle("/dates 2026-12-20 2027-01-10").text()).contains("20.12.2026 - 10.01.2027");
        assertThat(state.get().dateTo()).isEqualTo(LocalDate.of(2027, 1, 10));
        bot.handle("/dates 14");
        assertThat(state.get().dateTo()).isNull();
        assertThat(bot.handle("/dates nonsense").text()).startsWith("Try");
        assertThat(bot.handle("/dates").text()).contains("Step 5 of 5");
        bot.handle("/maxprice 150");
        assertThat(state.get().maxPrice()).isEqualByComparingTo("150");
    }

    @Test
    void settingsSurviveRestart() {
        bot.tap("svc:2");
        bot.handle("/dates 7");
        WatchState reloaded = newState();
        assertThat(reloaded.get().serviceVariantId()).isEqualTo(2L);
        assertThat(reloaded.get().daysAhead()).isEqualTo(7);
    }

    @Test
    void parsesShortDates() {
        LocalDate today = LocalDate.of(2026, 12, 18);
        assertThat(BotCommands.parseDate("20.12", today)).isEqualTo(LocalDate.of(2026, 12, 20));
        assertThat(BotCommands.parseDate("10.01", today)).isEqualTo(LocalDate.of(2027, 1, 10));
        assertThat(BotCommands.parseDate("5.2.2027", today)).isEqualTo(LocalDate.of(2027, 2, 5));
    }
}
