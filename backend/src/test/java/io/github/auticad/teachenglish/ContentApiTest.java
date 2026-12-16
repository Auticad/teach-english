package io.github.auticad.teachenglish;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static io.github.auticad.teachenglish.TestSupport.login;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {"spring.application.name=content-api-test",
        "spring.datasource.url=jdbc:h2:mem:contentapi;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"})
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ContentApiTest {

    @Autowired
    MockMvc mvc;

    @Test
    @Order(1)
    void un_utente_normale_non_puo_importare() throws Exception {
        MockHttpSession admin = login(mvc, "admin", "password-di-prova-1");
        mvc.perform(post("/api/admin/users").session(admin).with(csrf()).contentType("application/json")
                .content("{\"username\":\"studente\",\"password\":\"una-password-lunga\",\"role\":\"USER\"}"));
        MockHttpSession user = login(mvc, "studente", "una-password-lunga");
        mvc.perform(post("/api/admin/import/run").session(user).with(csrf())).andExpect(status().isForbidden());
    }

    @Test
    @Order(2)
    void l_admin_importa_e_il_rapporto_e_consultabile() throws Exception {
        MockHttpSession admin = login(mvc, "admin", "password-di-prova-1");
        mvc.perform(post("/api/admin/import/run").session(admin).with(csrf())).andExpect(status().isOk())
                .andExpect(jsonPath("$.inserted", greaterThan(1000)))
                .andExpect(jsonPath("$.filesSkipped.length()", greaterThan(10)));
        mvc.perform(get("/api/admin/import/last").session(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.inserted", greaterThan(1000)));
        // seconda esecuzione: niente duplicati
        mvc.perform(post("/api/admin/import/run").session(admin).with(csrf())).andExpect(status().isOk())
                .andExpect(jsonPath("$.inserted", is(0)));
    }

    @Test
    @Order(3)
    void elenco_filtri_modifica_e_approvazione_in_blocco() throws Exception {
        MockHttpSession admin = login(mvc, "admin", "password-di-prova-1");
        mvc.perform(get("/api/content").session(admin).param("kind", "QUESTION").param("status", "APPROVED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total", greaterThan(200)));
        // dopo la revisione non restano bozze del corso
        mvc.perform(get("/api/content").session(admin).param("status", "DRAFT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total", is(0)));

        var one = mvc.perform(get("/api/content").session(admin).param("kind", "SENTENCE").param("size", "1"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String id = one.replaceAll("(?s).*?\"items\":\\[\\{\"id\":(\\d+).*", "$1");
        mvc.perform(patch("/api/content/" + id).session(admin).with(csrf()).contentType("application/json")
                        .content("{\"status\":\"DRAFT\",\"translation\":\"corretta a mano\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status", is("DRAFT")))
                .andExpect(jsonPath("$.translation", is("corretta a mano")));
        mvc.perform(patch("/api/content/" + id).session(admin).with(csrf()).contentType("application/json")
                .content("{\"status\":\"BOH\"}")).andExpect(status().isBadRequest());

        mvc.perform(post("/api/content/approve-high").session(admin).with(csrf()).param("kind", "SENTENCE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.approved", greaterThan(0)));
        mvc.perform(get("/api/content/stats").session(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()", greaterThan(3)));
    }

    @Autowired
    org.springframework.jdbc.core.simple.JdbcClient jdbc;

    @Test
    @Order(4)
    void reimportazione_con_sostituzione_corregge_i_vecchi_elementi_e_rispetta_i_rifiuti() throws Exception {
        MockHttpSession admin = login(mvc, "admin", "password-di-prova-1");
        // un elemento vecchio e sbagliato, già approvato, che oggi si chiama diversamente
        jdbc.sql("""
                INSERT INTO content_item (kind, subtype, term, translation, status, source_ref, dedupe_key)
                VALUES ('VOCAB', 'PHRASAL', 'poin out', 'far notare', 'APPROVED', 'vecchio.txt', 'poin out')""").update();
        // un elemento corretto, ma con testo sporco e rifiutato dall'utente
        jdbc.sql("UPDATE content_item SET translation = 'sporco' WHERE kind = 'VOCAB' AND dedupe_key = 'point out'").update();
        jdbc.sql("UPDATE content_item SET status = 'REJECTED' WHERE kind = 'VOCAB' AND dedupe_key = 'give up'").update();

        mvc.perform(post("/api/admin/import/run").param("replace", "true").session(admin).with(csrf()))
                .andExpect(status().isOk());

        assertThat(jdbc.sql("SELECT status FROM content_item WHERE kind = 'VOCAB' AND dedupe_key = 'poin out'")
                .query(String.class).single()).as("elemento vecchio non più prodotto").isEqualTo("REJECTED");
        assertThat(jdbc.sql("SELECT translation FROM content_item WHERE kind = 'VOCAB' AND dedupe_key = 'point out'")
                .query(String.class).single()).as("testo riportato alla versione corretta").isEqualTo("Indicare; far notare");
        assertThat(jdbc.sql("SELECT status FROM content_item WHERE kind = 'VOCAB' AND dedupe_key = 'give up'")
                .query(String.class).single()).as("il rifiuto dell'utente resta").isEqualTo("REJECTED");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM content_item WHERE status = 'SUPERSEDED'").query(Long.class).single())
                .as("nessun elemento lasciato a metà").isZero();
    }
}
