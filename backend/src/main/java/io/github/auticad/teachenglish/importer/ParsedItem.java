package io.github.auticad.teachenglish.importer;

/** Elemento letto da un file del corso, prima del salvataggio. */
public record ParsedItem(String kind, String subtype, String term, String translation, String example, String extra,
                         String topic, String target, boolean highConfidence, String sourceRef, int position) {

    public ParsedItem withConfidence(boolean high) {
        return new ParsedItem(kind, subtype, term, translation, example, extra, topic, target, high, sourceRef, position);
    }
}
