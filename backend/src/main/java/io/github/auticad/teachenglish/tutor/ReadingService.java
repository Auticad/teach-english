package io.github.auticad.teachenglish.tutor;

import io.github.auticad.teachenglish.ai.LlmGateway;
import io.github.auticad.teachenglish.ai.Prompts;
import io.github.auticad.teachenglish.common.ApiException;
import io.github.auticad.teachenglish.tutor.TutorDtos.ImageText;
import io.github.auticad.teachenglish.usage.UsageService;
import org.springframework.stereotype.Service;

import java.util.Base64;
import java.util.Map;

/**
 * Lettura del testo da una foto o da uno screenshot. Il file viene controllato prima di arrivare al modello:
 * formato ammesso (JPEG, PNG, WEBP; niente SVG né PDF), firma del file coerente con il formato dichiarato,
 * dimensione massima. Il testo letto torna al browser e l'utente lo rivede prima di avviare la lezione.
 */
@Service
public class ReadingService {

    public static final int MAX_IMAGE_BYTES = 6 * 1024 * 1024;
    private static final Map<String, String> ALLOWED = Map.of("image/jpeg", "jpeg", "image/png", "png",
            "image/webp", "webp");

    public record ExtractRequest(String mime, String data) {
    }

    public record ExtractResponse(String text, String noteIt, boolean truncated, boolean simulated) {
    }

    private final LlmGateway llm;
    private final UsageService usage;

    public ReadingService(LlmGateway llm, UsageService usage) {
        this.llm = llm;
        this.usage = usage;
    }

    static boolean matchesSignature(String kind, byte[] b) {
        return switch (kind) {
            case "jpeg" -> b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF;
            case "png" -> b.length > 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G'
                    && b[4] == 0x0D && b[5] == 0x0A && b[6] == 0x1A && b[7] == 0x0A;
            case "webp" -> b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                    && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P';
            default -> false;
        };
    }

    public ExtractResponse extract(long userId, ExtractRequest req) {
        String kind = req == null || req.mime() == null ? null : ALLOWED.get(req.mime().strip().toLowerCase());
        if (kind == null) {
            throw ApiException.badRequest("Formato non ammesso: usa una foto JPEG, PNG o WEBP.");
        }
        if (req.data() == null || req.data().isBlank()) {
            throw ApiException.badRequest("Manca l'immagine.");
        }
        // controllo sulla lunghezza prima di decodificare: la forma base64 è circa 4/3 dei byte
        if (req.data().length() > MAX_IMAGE_BYTES / 3 * 4 + 16) {
            throw ApiException.badRequest("L'immagine è troppo grande (massimo 6 MB): riducila o ritaglia la pagina.");
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(req.data().strip());
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Immagine non valida.");
        }
        if (bytes.length > MAX_IMAGE_BYTES) {
            throw ApiException.badRequest("L'immagine è troppo grande (massimo 6 MB): riducila o ritaglia la pagina.");
        }
        if (!matchesSignature(kind, bytes)) {
            throw ApiException.badRequest("Il file non è un'immagine " + kind.toUpperCase() + " valida.");
        }

        usage.assertAllowed();
        var res = llm.callWithImage("image", Prompts.get("image-text"),
                "Read the text in the attached image. Return it as instructed.", bytes, req.mime().strip().toLowerCase(),
                ImageText.class);
        usage.record(userId, "image", res.tokensIn(), res.tokensOut(), res.simulated());

        String text = TutorService.sanitizeSource(res.value() == null ? null : res.value().text());
        boolean truncated = text.length() > TutorService.MAX_SOURCE_CHARS;
        if (truncated) {
            text = text.substring(0, TutorService.MAX_SOURCE_CHARS).strip();
        }
        String note = res.value() == null || res.value().noteIt() == null ? "" : res.value().noteIt().strip();
        if (text.isEmpty() && note.isEmpty()) {
            note = "Nell'immagine non ho trovato testo leggibile: prova con una foto più nitida e inquadrata.";
        }
        if (truncated) {
            note = (note + " Il testo era molto lungo: è stato tagliato al limite consentito.").strip();
        }
        return new ExtractResponse(text, note, truncated, res.simulated());
    }
}
