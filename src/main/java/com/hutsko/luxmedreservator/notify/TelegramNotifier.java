package com.hutsko.luxmedreservator.notify;

import com.hutsko.luxmedreservator.telegram.TelegramApi;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Sends plain-text messages to your Telegram chat; falls back to the log if Telegram is not configured. */
@Component
public class TelegramNotifier implements Notifier {

    private static final Logger log = LoggerFactory.getLogger(TelegramNotifier.class);

    private final TelegramApi telegram;

    public TelegramNotifier(TelegramApi telegram) {
        this.telegram = telegram;
        if (!telegram.enabled()) {
            log.warn("Telegram is not configured (TELEGRAM_BOT_TOKEN / TELEGRAM_CHAT_ID) - messages go to the log only");
        }
    }

    @Override
    public void send(String text) {
        log.info("NOTIFY: {}", text);
        telegram.sendMessage(text, null);
    }
}
