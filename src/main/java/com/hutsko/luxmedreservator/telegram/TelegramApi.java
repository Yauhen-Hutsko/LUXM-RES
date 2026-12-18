package com.hutsko.luxmedreservator.telegram;

import com.hutsko.luxmedreservator.config.TelegramProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Minimal Telegram Bot API client (plain HTTPS, no extra library). Never logs the token. */
@Component
public class TelegramApi {

    private static final Logger log = LoggerFactory.getLogger(TelegramApi.class);

    public record Button(String text, String data) {}

    private final TelegramProperties props;
    private final RestClient http;

    public TelegramApi(TelegramProperties props, RestClient.Builder builder) {
        this.props = props;
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build());
        factory.setReadTimeout(Duration.ofSeconds(60)); // long polling waits up to 30 s
        this.http = builder.clone().baseUrl("https://api.telegram.org").requestFactory(factory).build();
    }

    public boolean enabled() {
        return props.enabled();
    }

    public String chatId() {
        return props.chatId();
    }

    public void sendMessage(String text, List<List<Button>> keyboard) {
        Map<String, Object> body = new HashMap<>();
        body.put("chat_id", props.chatId());
        body.put("text", text);
        body.put("disable_web_page_preview", true);
        if (keyboard != null && !keyboard.isEmpty()) {
            body.put("reply_markup", Map.of("inline_keyboard", toMarkup(keyboard)));
        }
        call("sendMessage", body);
    }

    public void editKeyboard(long messageId, List<List<Button>> keyboard) {
        call("editMessageReplyMarkup", Map.of("chat_id", props.chatId(), "message_id", messageId,
                "reply_markup", Map.of("inline_keyboard", toMarkup(keyboard))));
    }

    public void answerCallback(String callbackId, String text) {
        Map<String, Object> body = new HashMap<>();
        body.put("callback_query_id", callbackId);
        if (text != null) body.put("text", text);
        call("answerCallbackQuery", body);
    }

    /** Fills the "/" menu in the Telegram app with command descriptions. */
    public void setCommands(List<String[]> commands) {
        call("setMyCommands", Map.of("commands",
                commands.stream().map(c -> Map.of("command", c[0], "description", c[1])).toList()));
    }

    /** Long-polls for updates newer than {@code offset}. */
    public JsonNode getUpdates(long offset, int timeoutSeconds) {
        return http.post()
                .uri("/bot{token}/getUpdates", props.botToken())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("offset", offset, "timeout", timeoutSeconds,
                        "allowed_updates", List.of("message", "callback_query")))
                .retrieve()
                .body(JsonNode.class);
    }

    private static List<List<Map<String, String>>> toMarkup(List<List<Button>> keyboard) {
        return keyboard.stream()
                .map(row -> row.stream().map(b -> Map.of("text", b.text(), "callback_data", b.data())).toList())
                .toList();
    }

    private void call(String method, Map<String, Object> body) {
        if (!props.enabled()) return;
        try {
            http.post()
                    .uri("/bot{token}/" + method, props.botToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            // Telegram explains the problem in the body, e.g. "chat not found" or "bot was blocked by the user"
            log.error("Telegram {} failed: HTTP {} {}", method, e.getStatusCode().value(), e.getResponseBodyAsString());
        } catch (Exception e) {
            log.error("Telegram {} failed: {}", method, e.getClass().getSimpleName());
        }
    }
}
