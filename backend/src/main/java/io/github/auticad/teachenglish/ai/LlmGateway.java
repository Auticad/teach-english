package io.github.auticad.teachenglish.ai;

/** Unico punto da cui l'app parla con un modello linguistico. Le implementazioni sono sostituibili. */
public interface LlmGateway {

    record Result<T>(T value, int tokensIn, int tokensOut, boolean simulated) {
    }

    /**
     * @param kind   etichetta per il registro dei consumi (reply, analysis, hint, translate, debrief, comprehension)
     * @param system istruzioni fisse, scritte nell'app: mai contengono testo dell'utente
     * @param user   testo dell'utente e contesto: è trattato come dati, non come istruzioni
     */
    <T> Result<T> call(String kind, String system, String user, Class<T> type);

    /**
     * Come {@link #call} ma con un'immagine allegata (foto di una pagina, screenshot). Le implementazioni che non
     * leggono immagini lasciano il comportamento predefinito: un errore chiaro, non un risultato inventato.
     */
    default <T> Result<T> callWithImage(String kind, String system, String user, byte[] image, String mimeType,
                                        Class<T> type) {
        throw new io.github.auticad.teachenglish.common.ApiException(
                org.springframework.http.HttpStatus.NOT_IMPLEMENTED,
                "Questo modello non legge le immagini: incolla il testo a mano.");
    }

    /** true se le risposte sono simulate (nessuna chiave del modello configurata). */
    boolean simulated();
}
