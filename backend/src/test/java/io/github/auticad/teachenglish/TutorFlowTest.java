package io.github.auticad.teachenglish;

import com.jayway.jsonpath.JsonPath;
import io.github.auticad.teachenglish.importer.ParsedItem;
import io.github.auticad.teachenglish.content.ContentRepo;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static io.github.auticad.teachenglish.TestSupport.login;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {"spring.application.name=tutor-flow-test",
        "spring.datasource.url=jdbc:h2:mem:tutorflow;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"})
class TutorFlowTest {

    private static final String TARGET = "flowtest";
    private static final String LONG_OK = "I usually spend the evening at home with my family and we cook together";

    @Autowired
    MockMvc mvc;
    @Autowired
    ContentRepo contentRepo;

    @BeforeAll
    static void noop() {
    }

    private void seedQuestions() {
        for (int i = 1; i <= 3; i++) {
            contentRepo.insertIfAbsent(new ParsedItem("QUESTION", null, "Flow test question number " + i + "?", null,
                    null, null, null, TARGET, true, "test", i), "APPROVED");
        }
    }

    private MockHttpSession admin() throws Exception {
        return login(mvc, "admin", "password-di-prova-1");
    }

    private String body(org.springframework.test.web.servlet.ResultActions r) throws Exception {
        return r.andReturn().getResponse().getContentAsString();
    }

    private String answerJson(String text) {
        return "{\"text\":\"" + text + "\",\"inputMode\":\"VOICE\",\"sttConfidence\":0.91,\"latencyMs\":3200,\"hintLevel\":0}";
    }

    @Test
    void lezione_completa_con_correzioni_riepilogo_ed_esportazione() throws Exception {
        seedQuestions();
        var s = admin();
        String started = body(mvc.perform(post("/api/sessions").session(s).with(csrf()).contentType("application/json")
                        .content("{\"mode\":\"INTERVIEW\",\"target\":\"" + TARGET + "\",\"count\":3}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.simulated", is(true)))
                .andExpect(jsonPath("$.session.queueTotal", is(3)))
                .andExpect(jsonPath("$.tutorTurn.text", containsString("Flow test question"))));
        int id = JsonPath.read(started, "$.session.id");

        // risposta 1 con due errori noti alla modalità dimostrativa
        String a1 = body(mvc.perform(post("/api/sessions/" + id + "/answer").session(s).with(csrf())
                        .contentType("application/json")
                        .content(answerJson("I am agree with the idea but he don't like it at all so we talk")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.queuePos", is(1)))
                .andExpect(jsonPath("$.tutorTurn.text", containsString("Next question"))));
        int userTurn = JsonPath.read(a1, "$.userTurn.id");

        // analisi (sincrona nei test): due correzioni
        mvc.perform(get("/api/sessions/" + id + "/turns/" + userTurn).session(s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.analysisStatus", is("DONE")))
                .andExpect(jsonPath("$.analysis.corrections.length()", is(2)))
                .andExpect(jsonPath("$.analysis.corrections[0].explanationIt", containsString("«")));

        mvc.perform(post("/api/sessions/" + id + "/hint").session(s).with(csrf()).param("level", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.text", containsString("question")));
        mvc.perform(post("/api/sessions/" + id + "/hint").session(s).with(csrf()).param("level", "3"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.level", is(3)));
        mvc.perform(post("/api/tutor/translate").session(s).with(csrf()).contentType("application/json")
                        .content("{\"text\":\"Come stai\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.english", is("How are you?")));

        // una risposta breve produce un approfondimento e non avanza di domanda
        mvc.perform(post("/api/sessions/" + id + "/answer").session(s).with(csrf()).contentType("application/json")
                        .content(answerJson("Yesterday I go to work")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.queuePos", is(1)))
                .andExpect(jsonPath("$.tutorTurn.text", containsString("little more")));
        // la risposta successiva avanza, anche se breve (un solo approfondimento per domanda)
        mvc.perform(post("/api/sessions/" + id + "/answer").session(s).with(csrf()).contentType("application/json")
                        .content(answerJson("Because it is simple")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.queuePos", is(2)));
        mvc.perform(post("/api/sessions/" + id + "/answer").session(s).with(csrf()).contentType("application/json")
                        .content(answerJson(LONG_OK)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.queueFinished", is(true)))
                .andExpect(jsonPath("$.tutorTurn.text", containsString("end lesson")));

        // il riepilogo non esiste finché la lezione è aperta
        mvc.perform(get("/api/sessions/" + id + "/export.md").session(s)).andExpect(status().isConflict());

        String ended = body(mvc.perform(post("/api/sessions/" + id + "/end").session(s).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.session.status", is("ENDED")))
                .andExpect(jsonPath("$.debrief.stats.userTurns", is(4)))
                .andExpect(jsonPath("$.debrief.stats.hintsUsed", is(0))));
        int corrections = JsonPath.read(ended, "$.debrief.stats.correctionCount");
        assertThat(corrections).isGreaterThanOrEqualTo(3);   // 2 + "Yesterday I go"
        assertThat((Iterable<?>) JsonPath.read(ended, "$.debrief.verbsAndTenses")).isNotEmpty();

        String md = mvc.perform(get("/api/sessions/" + id + "/export.md").session(s)).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("attachment")))
                .andExpect(content().contentTypeCompatibleWith("text/markdown")).andReturn().getResponse()
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(md).startsWith("---\n").contains("## Dialogo", "## Errori e correzioni", "I am agree",
                "## Verbi e tempi da ripassare", "| Categoria |", "**Tutor:**", "**Tu:**");

        // chiudere due volte non cambia nulla; rispondere dopo la chiusura è rifiutato
        mvc.perform(post("/api/sessions/" + id + "/end").session(s).with(csrf())).andExpect(status().isOk());
        mvc.perform(post("/api/sessions/" + id + "/answer").session(s).with(csrf()).contentType("application/json")
                .content(answerJson(LONG_OK))).andExpect(status().isConflict());
    }

    @Test
    void ricerca_lezioni_per_data_contesto_e_parola_chiave() throws Exception {
        var s = admin();
        // lezione conclusa, argomento «cucina-ricerca», con un errore noto alla modalità dimostrativa
        String started = body(mvc.perform(post("/api/sessions").session(s).with(csrf()).contentType("application/json")
                .content("{\"mode\":\"FREE\",\"topic\":\"cucina-ricerca\"}")).andExpect(status().isCreated()));
        int id = JsonPath.read(started, "$.session.id");
        mvc.perform(post("/api/sessions/" + id + "/answer").session(s).with(csrf()).contentType("application/json")
                .content(answerJson("I am agree that pineapple belongs on a pizza and he don't like it at all")))
                .andExpect(status().isOk());
        mvc.perform(post("/api/sessions/" + id + "/end").session(s).with(csrf())).andExpect(status().isOk());
        // lezione ancora aperta, altro argomento
        mvc.perform(post("/api/sessions").session(s).with(csrf()).contentType("application/json")
                .content("{\"mode\":\"FREE\",\"topic\":\"viaggi-ricerca\"}")).andExpect(status().isCreated());

        String today = java.time.LocalDate.now(java.time.ZoneId.of("Europe/Rome")).toString();
        String tomorrow = java.time.LocalDate.now(java.time.ZoneId.of("Europe/Rome")).plusDays(1).toString();

        // parola chiave: nel testo del dialogo (senza distinguere maiuscole), anche con più parole
        mvc.perform(get("/api/sessions").session(s).param("q", "PINEAPPLE")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()", is(1))).andExpect(jsonPath("$[0].id", is(id)));
        mvc.perform(get("/api/sessions").session(s).param("q", "pineapple pizza")).andExpect(jsonPath("$.length()", is(1)));
        mvc.perform(get("/api/sessions").session(s).param("q", "pineapple zebra")).andExpect(jsonPath("$.length()", is(0)));
        // più parole: tutte devono comparire, anche in campi diversi (dialogo e correzioni)
        mvc.perform(get("/api/sessions").session(s).param("q", "pineapple I am agree")).andExpect(jsonPath("$.length()", is(1)));
        // i caratteri jolly di LIKE sono trattati come testo
        mvc.perform(get("/api/sessions").session(s).param("q", "%")).andExpect(jsonPath("$.length()", is(0)));
        mvc.perform(get("/api/sessions").session(s).param("q", "_")).andExpect(jsonPath("$.length()", is(0)));

        // contesto: argomento esatto; l'elenco dei contesti li propone
        mvc.perform(get("/api/sessions").session(s).param("context", "cucina-ricerca"))
                .andExpect(jsonPath("$.length()", is(1))).andExpect(jsonPath("$[0].id", is(id)));
        mvc.perform(get("/api/sessions/contexts").session(s)).andExpect(status().isOk())
                .andExpect(jsonPath("$", org.hamcrest.Matchers.hasItems("cucina-ricerca", "viaggi-ricerca")));

        // stato e modalità
        mvc.perform(get("/api/sessions").session(s).param("status", "ACTIVE").param("context", "viaggi-ricerca"))
                .andExpect(jsonPath("$.length()", is(1)));
        mvc.perform(get("/api/sessions").session(s).param("status", "ENDED").param("context", "viaggi-ricerca"))
                .andExpect(jsonPath("$.length()", is(0)));
        mvc.perform(get("/api/sessions").session(s).param("mode", "INTERVIEW").param("context", "cucina-ricerca"))
                .andExpect(jsonPath("$.length()", is(0)));

        // date: gli estremi sono inclusi, domani esclude tutto, intervallo rovesciato rifiutato
        mvc.perform(get("/api/sessions").session(s).param("from", today).param("to", today).param("q", "pineapple"))
                .andExpect(jsonPath("$.length()", is(1)));
        mvc.perform(get("/api/sessions").session(s).param("from", tomorrow).param("q", "pineapple"))
                .andExpect(jsonPath("$.length()", is(0)));
        mvc.perform(get("/api/sessions").session(s).param("to", "2000-01-01").param("q", "pineapple"))
                .andExpect(jsonPath("$.length()", is(0)));
        mvc.perform(get("/api/sessions").session(s).param("from", tomorrow).param("to", today))
                .andExpect(status().isBadRequest());

        // senza filtri l'elenco resta quello completo; filtri vuoti sono ignorati
        mvc.perform(get("/api/sessions").session(s).param("q", "  ").param("context", "")).andExpect(status().isOk());
    }

    @Test
    void la_ricerca_non_mostra_lezioni_di_altri_utenti() throws Exception {
        var a = admin();
        mvc.perform(post("/api/admin/users").session(a).with(csrf()).contentType("application/json")
                .content("{\"username\":\"terzo\",\"password\":\"una-password-lunga\",\"role\":\"USER\"}"));
        String started = body(mvc.perform(post("/api/sessions").session(a).with(csrf()).contentType("application/json")
                .content("{\"mode\":\"FREE\",\"topic\":\"segreto-ricerca\"}")));
        int id = JsonPath.read(started, "$.session.id");
        mvc.perform(post("/api/sessions/" + id + "/answer").session(a).with(csrf()).contentType("application/json")
                .content(answerJson("My very private sentence about unicorns and rainbows today"))).andExpect(status().isOk());
        var other = login(mvc, "terzo", "una-password-lunga");
        mvc.perform(get("/api/sessions").session(other).param("q", "unicorns")).andExpect(jsonPath("$.length()", is(0)));
        mvc.perform(get("/api/sessions/contexts").session(other)).andExpect(jsonPath("$.length()", is(0)));
    }

    @Test
    void un_altro_utente_non_vede_le_lezioni_altrui() throws Exception {
        seedQuestions();
        var a = admin();
        mvc.perform(post("/api/admin/users").session(a).with(csrf()).contentType("application/json")
                .content("{\"username\":\"altro\",\"password\":\"una-password-lunga\",\"role\":\"USER\"}"));
        String started = body(mvc.perform(post("/api/sessions").session(a).with(csrf()).contentType("application/json")
                .content("{\"mode\":\"INTERVIEW\",\"target\":\"" + TARGET + "\",\"count\":1}")));
        int id = JsonPath.read(started, "$.session.id");
        var other = login(mvc, "altro", "una-password-lunga");
        mvc.perform(get("/api/sessions/" + id).session(other)).andExpect(status().isNotFound());
        mvc.perform(post("/api/sessions/" + id + "/answer").session(other).with(csrf()).contentType("application/json")
                .content(answerJson(LONG_OK))).andExpect(status().isNotFound());
        mvc.perform(delete("/api/sessions/" + id).session(other).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(get("/api/sessions").session(other)).andExpect(jsonPath("$.length()", is(0)));
    }

    @Test
    void senza_domande_per_la_struttura_scelta_l_avvio_e_rifiutato_con_un_messaggio_chiaro() throws Exception {
        mvc.perform(post("/api/sessions").session(admin()).with(csrf()).contentType("application/json")
                        .content("{\"mode\":\"INTERVIEW\",\"target\":\"struttura-inesistente\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message", containsString("Contenuti")));
    }

    @Test
    void modalita_libera_e_risposta_vuota() throws Exception {
        var s = admin();
        String started = body(mvc.perform(post("/api/sessions").session(s).with(csrf()).contentType("application/json")
                        .content("{\"mode\":\"FREE\",\"topic\":\"travel\"}")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.tutorTurn.text", containsString("travel"))));
        int id = JsonPath.read(started, "$.session.id");
        mvc.perform(post("/api/sessions/" + id + "/answer").session(s).with(csrf()).contentType("application/json")
                .content(answerJson("   "))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/sessions/" + id + "/answer").session(s).with(csrf()).contentType("application/json")
                        .content(answerJson("I like to travel by train because it is relaxing")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.queueTotal", is(0)));
        // il testo con graffe e virgolette triple non deve rompere nulla
        mvc.perform(post("/api/sessions/" + id + "/answer").session(s).with(csrf()).contentType("application/json")
                        .content(answerJson("I said {x} and \\\"\\\"\\\" something {{name}} to my friend today")))
                .andExpect(status().isOk());
    }

    @Test
    void il_tetto_di_sicurezza_ferma_le_chiamate_e_si_puo_rialzare() throws Exception {
        var s = admin();
        String started = body(mvc.perform(post("/api/sessions").session(s).with(csrf()).contentType("application/json")
                .content("{\"mode\":\"FREE\"}")));
        int id = JsonPath.read(started, "$.session.id");
        // una risposta prima, così il registro dei consumi contiene sicuramente delle chiamate (risposta + analisi)
        mvc.perform(post("/api/sessions/" + id + "/answer").session(s).with(csrf()).contentType("application/json")
                .content(answerJson(LONG_OK))).andExpect(status().isOk());
        String today = body(mvc.perform(get("/api/usage/today").session(s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.simulatedOnly").exists()));
        int calls = JsonPath.read(today, "$.calls");
        assertThat(calls).isGreaterThanOrEqualTo(2);
        try {
            mvc.perform(put("/api/admin/limits").session(s).with(csrf()).contentType("application/json")
                    .content("{\"maxCalls\":" + Math.max(1, calls) + ",\"maxCostUsd\":0}")).andExpect(status().isOk());
            mvc.perform(post("/api/sessions/" + id + "/answer").session(s).with(csrf()).contentType("application/json")
                            .content(answerJson(LONG_OK)))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.message", containsString("Impostazioni")));
        } finally {
            mvc.perform(put("/api/admin/limits").session(s).with(csrf()).contentType("application/json")
                    .content("{\"maxCalls\":0,\"maxCostUsd\":0}")).andExpect(status().isOk());
        }
        mvc.perform(post("/api/sessions/" + id + "/answer").session(s).with(csrf()).contentType("application/json")
                .content(answerJson(LONG_OK))).andExpect(status().isOk());
    }
}
