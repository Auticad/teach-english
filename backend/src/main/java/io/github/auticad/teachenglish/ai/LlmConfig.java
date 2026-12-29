package io.github.auticad.teachenglish.ai;

import io.github.auticad.teachenglish.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Locale;

/**
 * Sceglie il fornitore del modello da configurazione (AI_PROVIDER = openai | anthropic). Con la chiave del fornitore
 * scelto mancante l'app parte lo stesso in modalità dimostrativa. Solo il fornitore scelto viene attivato da Spring AI
 * (proprietà spring.ai.model.chat), così le due chiavi non si confondono.
 */
@Configuration
public class LlmConfig {

    private static final Logger log = LoggerFactory.getLogger(LlmConfig.class);

    @Bean
    LlmGateway llmGateway(ObjectProvider<ChatClient.Builder> builder, AppProperties props,
                          @Value("${spring.ai.openai.api-key:not-configured}") String openaiKey,
                          @Value("${spring.ai.anthropic.api-key:not-configured}") String anthropicKey,
                          @Value("${spring.ai.openai.chat.model:}") String openaiModel,
                          @Value("${spring.ai.anthropic.chat.options.model:}") String anthropicModel) {
        String provider = props.ai().provider() == null ? "openai" : props.ai().provider().trim().toLowerCase(Locale.ROOT);
        String keyName;
        String key;
        String model;
        switch (provider) {
            case "openai" -> {
                keyName = "OPENAI_API_KEY";
                key = openaiKey;
                model = openaiModel;
            }
            case "anthropic" -> {
                keyName = "APP_ANTHROPIC_API_KEY";
                key = anthropicKey;
                model = anthropicModel;
            }
            default -> throw new IllegalStateException(
                    "AI_PROVIDER non valido: '" + provider + "'. Valori ammessi: openai, anthropic.");
        }
        boolean configured = key != null && !key.isBlank() && !"not-configured".equals(key);
        if (!configured || builder.getIfAvailable() == null) {
            log.warn("{} non impostata (fornitore: {}): l'app risponde in MODALITÀ DIMOSTRATIVA (risposte simulate).",
                    keyName, provider);
            return new FakeGateway();
        }
        log.info("Modello reale attivo: fornitore={}, modello={}", provider, model);
        return new SpringAiGateway(builder.getObject().build());
    }
}
