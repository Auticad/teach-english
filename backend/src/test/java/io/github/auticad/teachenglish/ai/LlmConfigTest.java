package io.github.auticad.teachenglish.ai;

import io.github.auticad.teachenglish.config.AppProperties;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;

import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LlmConfigTest {

    private static AppProperties props(String provider) {
        return new AppProperties(new AppProperties.Admin("admin", "x"),
                new AppProperties.Ai(200, 2, 0.10, 0.50, false, provider),
                new AppProperties.Security(5, 10), ZoneId.of("Europe/Rome"));
    }

    @SuppressWarnings("unchecked")
    private static ObjectProvider<ChatClient.Builder> noBuilder() {
        ObjectProvider<ChatClient.Builder> p = mock(ObjectProvider.class);
        when(p.getIfAvailable()).thenReturn(null);
        return p;
    }

    @Test
    void senza_la_chiave_del_fornitore_scelto_si_usa_la_modalita_dimostrativa() {
        var cfg = new LlmConfig();
        // chiave OpenAI presente ma fornitore Anthropic senza chiave: non si usa la chiave dell'altro fornitore
        var gw = cfg.llmGateway(noBuilder(), props("anthropic"), "sk-openai", "not-configured", "m", "m2");
        assertThat(gw).isInstanceOf(FakeGateway.class);
        assertThat(gw.simulated()).isTrue();
        var gw2 = cfg.llmGateway(noBuilder(), props("openai"), "not-configured", "sk-ant", "m", "m2");
        assertThat(gw2).isInstanceOf(FakeGateway.class);
    }

    @Test
    void un_fornitore_sconosciuto_ferma_l_avvio_con_un_messaggio_chiaro() {
        assertThatThrownBy(() -> new LlmConfig().llmGateway(noBuilder(), props("gemini"), "a", "b", "m", "m2"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("AI_PROVIDER")
                .hasMessageContaining("openai, anthropic");
    }
}
