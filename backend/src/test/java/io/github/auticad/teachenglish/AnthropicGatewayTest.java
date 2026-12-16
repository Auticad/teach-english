package io.github.auticad.teachenglish;

import com.sun.net.httpserver.HttpServer;
import io.github.auticad.teachenglish.ai.LlmGateway;
import io.github.auticad.teachenglish.ai.SpringAiGateway;
import io.github.auticad.teachenglish.tutor.TutorDtos.Translation;
import io.github.auticad.teachenglish.tutor.TutorDtos.ImageText;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Con AI_PROVIDER=anthropic e una chiave, l'app usa il client Anthropic. Qui il «servizio Anthropic» è un piccolo
 * server locale: si verifica la richiesta (percorso, chiave, modello, limite di token) e la lettura della risposta
 * e dei token. Nessuna chiamata reale e nessuna chiave vera.
 */
@SpringBootTest
@ActiveProfiles("test")
class AnthropicGatewayTest {

    static final CopyOnWriteArrayList<String> requests = new CopyOnWriteArrayList<>();
    static final CopyOnWriteArrayList<String> keys = new CopyOnWriteArrayList<>();
    static final HttpServer server = start();

    private static HttpServer start() {
        try {
            var s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            s.createContext("/", ex -> {
                requests.add(ex.getRequestMethod() + " " + ex.getRequestURI().getPath() + " " + new String(
                        ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                keys.add(String.valueOf(ex.getRequestHeaders().getFirst("x-api-key")));
                byte[] out = ("{\"id\":\"msg_test\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"claude-haiku-5-5\","
                        + "\"content\":[{\"type\":\"text\",\"text\":\"{\\\"english\\\":\\\"How are you?\\\",\\\"tipIt\\\":\\\"Formula comune.\\\"}\"}],"
                        + "\"stop_reason\":\"end_turn\",\"stop_sequence\":null,"
                        + "\"usage\":{\"input_tokens\":123,\"output_tokens\":45}}").getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("Content-Type", "application/json");
                ex.sendResponseHeaders(200, out.length);
                try (var os = ex.getResponseBody()) {
                    os.write(out);
                }
            });
            s.start();
            return s;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> "jdbc:h2:mem:anthropic;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1");
        r.add("spring.ai.model.chat", () -> "anthropic");
        r.add("app.ai.provider", () -> "anthropic");
        r.add("spring.ai.anthropic.api-key", () -> "sk-ant-chiave-di-prova");
        r.add("spring.ai.anthropic.base-url", () -> "http://127.0.0.1:" + server.getAddress().getPort());
        r.add("spring.ai.anthropic.chat.options.model", () -> "claude-haiku-5-5");
        r.add("spring.ai.anthropic.chat.options.max-tokens", () -> "2048");
    }

    @AfterAll
    static void stop() {
        server.stop(0);
    }

    @Autowired
    LlmGateway gateway;

    @Test
    void con_il_fornitore_anthropic_la_richiesta_e_la_lettura_dei_token_sono_corrette() {
        assertThat(gateway).isInstanceOf(SpringAiGateway.class);
        assertThat(gateway.simulated()).isFalse();

        int before = requests.size();
        var res = gateway.call("translate", "Traduci in inglese.", "Come stai", Translation.class);

        assertThat(res.value().english()).isEqualTo("How are you?");
        assertThat(res.tokensIn()).isEqualTo(123);
        assertThat(res.tokensOut()).isEqualTo(45);
        assertThat(res.simulated()).isFalse();
        assertThat(requests).hasSize(before + 1);
        assertThat(requests.get(before)).startsWith("POST /v1/messages ").contains("\"claude-haiku-5-5\"", "\"max_tokens\":2048",
                "Come stai");
        assertThat(keys.get(before)).isEqualTo("sk-ant-chiave-di-prova");
    }

    @Test
    void con_un_immagine_la_richiesta_contiene_il_blocco_immagine() {
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 1, 2, 3, 4};
        int before = requests.size();
        // la risposta del server finto è una traduzione: basta per controllare il formato della richiesta
        try {
            gateway.callWithImage("image", "Leggi il testo.", "Leggi.", jpeg, "image/jpeg", ImageText.class);
        } catch (RuntimeException ignored) {
            // la risposta finta non ha i campi di ImageText: qui conta solo la richiesta inviata
        }
        assertThat(requests.size()).isGreaterThan(before);
        String req = requests.get(requests.size() - 1);
        assertThat(req).startsWith("POST /v1/messages ").contains("\"type\":\"image\"", "image/jpeg",
                java.util.Base64.getEncoder().encodeToString(jpeg));
    }
}
