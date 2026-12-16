package io.github.auticad.teachenglish;

import io.github.auticad.teachenglish.importer.CourseParsers;
import io.github.auticad.teachenglish.importer.Lang;
import io.github.auticad.teachenglish.importer.ParsedItem;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CourseParsersTest {

    private final Map<String, Integer> discarded = new HashMap<>();

    private List<ParsedItem> generic(String name, String... lines) {
        return CourseParsers.generic("t/" + name, name, List.of(lines), discarded);
    }

    @Test
    void riconosce_la_lingua_dalle_parole_funzionali() {
        assertThat(Lang.detect("She went to Spain last summer.")).isEqualTo(Lang.L.EN);
        assertThat(Lang.detect("È andata in Spagna la scorsa estate.")).isEqualTo(Lang.L.IT);
        assertThat(Lang.detect("migliorare")).isEqualTo(Lang.L.UNKNOWN);
    }

    @Test
    void verbo_frasale_con_traduzione_ed_esempio() {
        var r = generic("Verbi frasali1.txt", "bring up - menzionare", "I brought up an interesting idea.", "",
                "carry on - continuare", "Despite the noise, I carried on studying.");
        assertThat(r).hasSize(2);
        assertThat(r.get(0).term()).isEqualTo("bring up");
        assertThat(r.get(0).translation()).isEqualTo("menzionare");
        assertThat(r.get(0).example()).startsWith("I brought up");
        assertThat(r.get(0).kind()).isEqualTo("VOCAB");
        assertThat(r.get(0).subtype()).isEqualTo("PHRASAL");
        assertThat(r.get(0).highConfidence()).isTrue();
    }

    @Test
    void coppia_con_freccia_in_entrambe_le_direzioni() {
        var r = generic("nuove parole.txt", "to grab --> afferrare", "rotto una gamba --> broke my leg");
        assertThat(r).extracting(ParsedItem::term).containsExactly("to grab", "broke my leg");
        assertThat(r).extracting(ParsedItem::translation).containsExactly("afferrare", "rotto una gamba");
    }

    @Test
    void parola_sola_orientata_dalla_desinenza() {
        var r = generic("traduzione di parole.txt", "pollo --> chicken");
        assertThat(r).hasSize(1);
        assertThat(r.get(0).term()).isEqualTo("chicken");
        assertThat(r.get(0).highConfidence()).as("direzione solo stimata").isFalse();
    }

    @Test
    void frase_inglese_con_traduzione_sulla_riga_dopo() {
        var r = generic("es_condizionale.txt", "1. If you heat ice, it melts.", "Se scaldi il ghiaccio, si scioglie");
        assertThat(r).hasSize(1);
        assertThat(r.get(0).kind()).isEqualTo("SENTENCE");
        assertThat(r.get(0).target()).isEqualTo("conditional");
        assertThat(r.get(0).translation()).startsWith("Se scaldi");
    }

    @Test
    void la_risposta_dopo_una_domanda_non_si_importa() {
        var r = generic("futuro1.txt", "1. What are you going to do this weekend?",
                "I am going to visit my parents and cook something together.",
                "Andrò a trovare i miei genitori e cucineremo qualcosa insieme.");
        assertThat(r).extracting(ParsedItem::kind).containsExactly("QUESTION");
        assertThat(discarded).containsKey("risposte a domande (testo personale o generato)");
    }

    @Test
    void blocchi_con_traduzione_etichettata_sono_scartati() {
        var r = generic("Simple_past2.txt", "**1. What did you eat last night?**", "I ate pasta.",
                "**Traduzione:** Ho mangiato la pasta.");
        assertThat(r).extracting(ParsedItem::kind).containsExactly("QUESTION");
    }

    @Test
    void etichette_in_testa_sono_tolte() {
        var r = generic("x.txt", "Question: Have you ever lost your keys or your phone?");
        assertThat(r).hasSize(1);
        assertThat(r.get(0).term()).isEqualTo("Have you ever lost your keys or your phone?");
    }

    @Test
    void testo_della_persona_dell_ia_non_entra() {
        var r = generic("x.txt", "I'm an AI that helps you create images --> sono una IA che crea immagini");
        assertThat(r).isEmpty();
    }

    @Test
    void tabella_dei_tre_tempi() {
        var r = CourseParsers.tenseTable("t", List.of("       to add            added           added                 aggiungere",
                "       to begin           began           begun             iniziare, cominciare"), discarded);
        assertThat(r).hasSize(2);
        assertThat(r.get(0).subtype()).isEqualTo("REGULAR");
        assertThat(r.get(1).subtype()).isEqualTo("IRREGULAR");
        assertThat(r.get(1).extra()).isEqualTo("began|begun");
    }

    @Test
    void elenco_curato_con_titoli_e_numeri_con_tabulazione() {
        var r = CourseParsers.curatedQuestions("t", List.of("preambolo", "", "Zero Conditional (facts and routines)",
                "\t1.\tWhat happens if you skip breakfast?", "SPORT", "1. Do you play any sport?"), discarded);
        assertThat(r).hasSize(2);
        assertThat(r.get(0).target()).isEqualTo("zero conditional");
        assertThat(r.get(1).topic()).isEqualTo("Sport");
    }
}
