package io.github.auticad.teachenglish;

import com.sun.net.httpserver.HttpServer;
import io.github.auticad.teachenglish.ai.LlmGateway;
import io.github.auticad.teachenglish.ai.SpringAiGateway;
import io.github.auticad.teachenglish.tutor.TutorDtos.Translation;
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
 * Regressione: con entrambi i fornitori nel progetto e AI_PROVIDER=openai (predefinito) il percorso esistente deve
 * continuare a funzionare, senza interferenze dal client Anthropic. Il «servizio OpenAI» è un server locale.
 */
@SpringBootTest
@ActiveProfiles("test")
class OpenAiGatewayWithBothStartersTest {

    static final CopyOnWriteArrayList<String> requests = new CopyOnWriteArrayList<>();
    static final CopyOnWriteArrayList<String> keys = new CopyOnWriteArrayList<>();
    static final HttpServer server = start();

    private static HttpServer start() {
        try {
            var s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            s.createContext("/", ex -> {
                requests.add(ex.getRequestMethod() + " " + ex.getRequestURI().getPath() + " " + new String(
                        ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                keys.add(String.valueOf(ex.getRequestHeaders().getFirst("Authorization")));
                byte[] out = ("{\"id\":\"cmpl-test\",\"object\":\"chat.completion\",\"created\":1,\"model\":\"gpt-6-luna\","
                        + "\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":\"{\\\"english\\\":\\\"How are you?\\\",\\\"tipIt\\\":\\\"Formula comune.\\\"}\"},\"finish_reason\":\"stop\"}],"
                        + "\"usage\":{\"prompt_tokens\":123,\"completion_tokens\":45,\"total_tokens\":168}}").getBytes(StandardCharsets.UTF_8);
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
        r.add("spring.datasource.url", () -> "jdbc:h2:mem:openaiboth;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1");
        r.add("spring.ai.model.chat", () -> "openai");
        r.add("app.ai.provider", () -> "openai");
        r.add("spring.ai.openai.api-key", () -> "sk-openai-chiave-di-prova");
        r.add("spring.ai.openai.base-url", () -> "http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
        r.add("spring.ai.openai.chat.model", () -> "gpt-6-luna");
    }

    @AfterAll
    static void stop() {
        server.stop(0);
    }

    @Autowired
    LlmGateway gateway;

    @Test
    void con_il_fornitore_openai_e_il_client_anthropic_presente_la_richiesta_resta_corretta() {
        assertThat(gateway).isInstanceOf(SpringAiGateway.class);
        assertThat(gateway.simulated()).isFalse();

        var res = gateway.call("translate", "Traduci in inglese.", "Come stai", Translation.class);

        assertThat(res.value().english()).isEqualTo("How are you?");
        assertThat(res.tokensIn()).isEqualTo(123);
        assertThat(res.tokensOut()).isEqualTo(45);
        assertThat(res.simulated()).isFalse();
        assertThat(requests).hasSize(1);
        assertThat(requests.get(0)).startsWith("POST ").contains("chat/completions", "\"gpt-6-luna\"", "Come stai");
        assertThat(keys.get(0)).isEqualTo("Bearer sk-openai-chiave-di-prova");
    }
}
