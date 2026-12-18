package com.hutsko.luxmedreservator.telegram;

import com.hutsko.luxmedreservator.config.WatchState;
import com.hutsko.luxmedreservator.luxmed.LuxmedClient;
import com.hutsko.luxmedreservator.watch.SlotWatcher;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.List;

/**
 * Listens for your Telegram messages (long polling, no public URL needed) and answers them.
 * Only messages from TELEGRAM_CHAT_ID are accepted; everyone else is ignored.
 */
@Component
@ConditionalOnProperty(name = "app.mode", havingValue = "watch", matchIfMissing = true)
public class TelegramBot {

    private static final Logger log = LoggerFactory.getLogger(TelegramBot.class);

    private final TelegramApi telegram;
    private final BotCommands commands;
    private volatile boolean running = true;
    private Thread thread;

    public TelegramBot(TelegramApi telegram, WatchState state, LuxmedClient luxmed, SlotWatcher watcher) {
        this.telegram = telegram;
        this.commands = new BotCommands(state, luxmed, watcher::lastCheck);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (!telegram.enabled()) return;
        telegram.setCommands(List.of(
                new String[]{"setup", "Guided setup, step by step"},
                new String[]{"status", "What I'm watching now"},
                new String[]{"go", "Start watching"},
                new String[]{"stop", "Pause"},
                new String[]{"service", "Choose the kind of visit"},
                new String[]{"clinics", "Choose clinics"},
                new String[]{"doctors", "Choose doctors"},
                new String[]{"time", "Morning / afternoon / evening"},
                new String[]{"dates", "How far ahead to look"},
                new String[]{"autobook", "Book for me or only alert me"},
                new String[]{"help", "All commands"}));
        thread = Thread.ofVirtual().name("telegram-bot").start(this::loop);
    }

    @PreDestroy
    public void stop() {
        running = false;
        if (thread != null) thread.interrupt();
    }

    private void loop() {
        long offset = 0;
        while (running) {
            try {
                JsonNode res = telegram.getUpdates(offset, 30);
                for (JsonNode update : res.path("result")) {
                    offset = update.path("update_id").asLong() + 1;
                    handle(update);
                }
            } catch (Exception e) {
                if (!running) return;
                log.warn("Telegram polling problem: {}", e.getClass().getSimpleName());
                sleep(10_000);
            }
        }
    }

    private void handle(JsonNode update) {
        JsonNode message = update.path("message");
        JsonNode callback = update.path("callback_query");
        String chatId = !message.isMissingNode()
                ? message.path("chat").path("id").asString()
                : callback.path("message").path("chat").path("id").asString();
        if (!telegram.chatId().equals(chatId)) {
            log.warn("Ignoring Telegram update from another chat ({})", chatId);
            return;
        }
        try {
            if (!message.isMissingNode() && message.has("text")) {
                BotCommands.Reply r = commands.handle(message.path("text").asString());
                telegram.sendMessage(r.text(), r.keyboard());
            } else if (!callback.isMissingNode()) {
                BotCommands.Tap tap = commands.tap(callback.path("data").asString());
                telegram.answerCallback(callback.path("id").asString(), tap.toast());
                if (tap.newKeyboard() != null) {
                    telegram.editKeyboard(callback.path("message").path("message_id").asLong(), tap.newKeyboard());
                }
                if (tap.followUp() != null) {
                    telegram.sendMessage(tap.followUp().text(), tap.followUp().keyboard());
                }
            }
        } catch (Exception e) {
            log.warn("Command failed", e);
            telegram.sendMessage("Sorry, that failed: " + e.getMessage(), null);
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
