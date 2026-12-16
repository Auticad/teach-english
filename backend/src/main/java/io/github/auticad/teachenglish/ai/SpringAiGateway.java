package io.github.auticad.teachenglish.ai;

import io.github.auticad.teachenglish.common.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.http.HttpStatus;

/** Chiamate reali tramite Spring AI. Il fornitore (OpenAI o Anthropic) si cambia da configurazione, non da codice. */
public class SpringAiGateway implements LlmGateway {

    private static final Logger log = LoggerFactory.getLogger(SpringAiGateway.class);

    private final ChatClient client;

    public SpringAiGateway(ChatClient client) {
        this.client = client;
    }

    @Override
    public <T> Result<T> call(String kind, String system, String user, Class<T> type) {
        try {
            // i testi passano come parametri: Spring AI tratta le {graffe} del testo come segnaposto di modello
            var re = client.prompt()
                    .system(s -> s.text("{instructions}").param("instructions", system))
                    .user(u -> u.text("{input}").param("input", user))
                    .call().responseEntity(type);
            int in = 0;
            int out = 0;
            if (re.response() != null && re.response().getMetadata() != null) {
                Usage usage = re.response().getMetadata().getUsage();
                if (usage != null) {
                    in = usage.getPromptTokens() == null ? 0 : usage.getPromptTokens();
                    out = usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens();
                }
            }
            if (re.entity() == null) {
                throw new IllegalStateException("risposta vuota");
            }
            return new Result<>(re.entity(), in, out, false);
        } catch (RuntimeException e) {
            // niente contenuto dell'utente nel log: solo il tipo di richiesta e la causa tecnica
            log.warn("Chiamata al modello fallita (tipo={}): {}", kind, e.toString());
            throw new ApiException(HttpStatus.BAD_GATEWAY,
                    "Il servizio di intelligenza artificiale non ha risposto. Riprova tra poco.");
        }
    }

    @Override
    public <T> Result<T> callWithImage(String kind, String system, String user, byte[] image, String mimeType,
                                       Class<T> type) {
        try {
            var mime = org.springframework.util.MimeTypeUtils.parseMimeType(mimeType);
            var resource = new org.springframework.core.io.ByteArrayResource(image);
            var re = client.prompt()
                    .system(s -> s.text("{instructions}").param("instructions", system))
                    .user(u -> u.text("{input}").param("input", user).media(mime, resource))
                    .call().responseEntity(type);
            int in = 0;
            int out = 0;
            if (re.response() != null && re.response().getMetadata() != null) {
                Usage usage = re.response().getMetadata().getUsage();
                if (usage != null) {
                    in = usage.getPromptTokens() == null ? 0 : usage.getPromptTokens();
                    out = usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens();
                }
            }
            if (re.entity() == null) {
                throw new IllegalStateException("risposta vuota");
            }
            return new Result<>(re.entity(), in, out, false);
        } catch (RuntimeException e) {
            // né l'immagine né il testo letto finiscono nel log
            log.warn("Lettura dell'immagine fallita (tipo={}): {}", kind, e.toString());
            throw new ApiException(HttpStatus.BAD_GATEWAY,
                    "Non sono riuscito a leggere l'immagine con il modello scelto. Riprova, o incolla il testo a mano.");
        }
    }

    @Override
    public boolean simulated() {
        return false;
    }
}
