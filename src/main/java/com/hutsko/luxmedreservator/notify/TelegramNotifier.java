package com.hutsko.luxmedreservator.notify;

import com.hutsko.luxmedreservator.config.TelegramProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.Map;

/** Sends plain-text messages through the Telegram Bot API; falls back to the log if not configured. */
@Component
public class TelegramNotifier implements Notifier {

    private static final Logger log = LoggerFactory.getLogger(TelegramNotifier.class);

    private final TelegramProperties props;
    private final RestClient http;

    public TelegramNotifier(TelegramProperties props, RestClient.Builder builder) {
        this.props = props;
        this.http = builder.clone().baseUrl("https://api.telegram.org").build();
        if (!props.enabled()) {
            log.warn("Telegram is not configured (TELEGRAM_BOT_TOKEN / TELEGRAM_CHAT_ID) - messages go to the log only");
        }
    }

    @Override
    public void send(String text) {
        log.info("NOTIFY: {}", text);
        if (!props.enabled()) {
            return;
        }
        try {
            http.post()
                    .uri("/bot{token}/sendMessage", props.botToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("chat_id", props.chatId(), "text", text, "disable_web_page_preview", true))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            // Telegram explains the problem in the body, e.g. "chat not found" or "bot was blocked by the user"
            log.error("Telegram send failed: HTTP {} {}", e.getStatusCode().value(), e.getResponseBodyAsString());
        } catch (Exception e) {
            // never let a notification failure kill the watcher; never log the token (it is part of the URL)
            log.error("Telegram send failed: {}", e.getClass().getSimpleName());
        }
    }
}
