package io.github.auticad.teachenglish;

import io.github.auticad.teachenglish.importer.ContentCleaner;
import io.github.auticad.teachenglish.importer.ParsedItem;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

class ContentCleanerTest {

    private static ParsedItem item(String kind, String term, String tr, String ex) {
        return new ParsedItem(kind, null, term, tr, ex, null, null, null, true, "t.txt", 0);
    }

    private final ContentCleaner cleaner = ContentCleaner.load();
    private final Map<String, Integer> discarded = new TreeMap<>();

    private ParsedItem clean(String kind, String term, String tr, String ex) {
        return cleaner.clean(item(kind, term, tr, ex), discarded);
    }

    @Test
    void toglie_i_residui_di_formattazione() {
        assertThat(clean("SENTENCE", "> She made up a story.", "> Lei si è inventata una storia.", null).term())
                .isEqualTo("She made up a story.");
        assertThat(clean("SENTENCE", "> She made up a story.", "> Lei si è inventata una storia.", null).translation())
                .isEqualTo("Lei si è inventata una storia.");
        assertThat(clean("SENTENCE", "He turned up late.", "*È arrivato tardi.*", null).translation()).isEqualTo("È arrivato tardi.");
        assertThat(clean("SENTENCE", "Turn up – *He didn’t turn up at the party.*", "Non si è presentato.", null).term())
                .isEqualTo("He didn’t turn up at the party.");
        assertThat(clean("SENTENCE", "*oppure* *I work out three times a week.*", "Mi alleno.", null).term())
                .isEqualTo("I work out three times a week.");
        assertThat(clean("SENTENCE", "Yes, I go.", "👉 Sì, vado.", null).translation()).isEqualTo("Sì, vado.");
        assertThat(clean("SENTENCE", "Pasta.", "Italiano: Pasta.", null).translation()).isEqualTo("Pasta.");
    }

    @Test
    void connettivi_tra_trattini_e_inizio_frase() {
        assertThat(clean("SENTENCE", "You can use my car -as long as- you bring it back.", "x", null).term())
                .isEqualTo("You can use my car as long as you bring it back.");
        assertThat(clean("SENTENCE", "-If only- I had more time, I would study.", "x", null).term())
                .isEqualTo("If only I had more time, I would study.");
        assertThat(clean("VOCAB", "close-up", "primo piano", null).term()).isEqualTo("close-up");
    }

    @Test
    void maiuscole_punteggiatura_e_accenti() {
        assertThat(clean("SENTENCE", "my dog hates being wet from the rain", "il mio cane odia bagnarsi", null).term())
                .isEqualTo("My dog hates being wet from the rain.");
        assertThat(clean("SENTENCE", "I did it..... ", "Ho fatto", null).term()).isEqualTo("I did it.");
        assertThat(clean("QUESTION", "do you like tea", null, null).term()).isEqualTo("Do you like tea?");
        assertThat(clean("SENTENCE", "I was late.", "ero in ritardo perchè pioveva", null).translation())
                .isEqualTo("Ero in ritardo perché pioveva.");
        assertThat(clean("VOCAB", "i'll have a pizza", "prendo una pizza", null).term()).isEqualTo("I'll have a pizza");
        // «i» articolo italiano non va maiuscolizzato
        assertThat(clean("SENTENCE", "They are late.", "sono arrivati i miei amici", null).translation())
                .isEqualTo("Sono arrivati i miei amici.");
    }

    @Test
    void la_revisione_manuale_corregge_scarta_e_aggiunge() {
        var fixed = clean("VOCAB", "poin out", "far notare", "She pointed out the best restaurant in town.");
        assertThat(fixed.term()).isEqualTo("point out");
        assertThat(fixed.translation()).isEqualTo("far notare");
        assertThat(clean("VOCAB", "present continuous.", "Azione pianificata", null)).isNull();
        assertThat(discarded).isNotEmpty();
        var added = cleaner.additions();
        assertThat(added).extracting(ParsedItem::term).contains("headphones", "earrings", "suitcase", "How bad is it?");
        assertThat(added).allMatch(a -> a.sourceRef().equals(ContentCleaner.REVIEW_SOURCE));
    }

    @Test
    void elementi_non_toccati_restano_uguali() {
        var p = clean("VOCAB", "give up", "Rinunciare", null);
        assertThat(p.term()).isEqualTo("give up");
        assertThat(p.translation()).isEqualTo("Rinunciare");
    }
}
