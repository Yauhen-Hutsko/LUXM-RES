package com.hutsko.luxmedreservator.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Telegram bot settings. Bound from TELEGRAM_BOT_TOKEN / TELEGRAM_CHAT_ID (.env).
 * When either is blank, notifications are only written to the log.
 */
@ConfigurationProperties(prefix = "telegram")
public record TelegramProperties(String botToken, String chatId) {

    public boolean enabled() {
        return botToken != null && !botToken.isBlank() && chatId != null && !chatId.isBlank();
    }

    @Override
    public String toString() {
        return "TelegramProperties[botToken=***, chatId=" + chatId + "]";
    }
}
