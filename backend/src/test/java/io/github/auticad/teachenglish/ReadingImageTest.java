package io.github.auticad.teachenglish;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Base64;

import static io.github.auticad.teachenglish.TestSupport.login;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Lettura del testo da immagini: controlli sul file, tetto di consumo, accesso riservato. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {"spring.application.name=reading-image-test",
        "spring.datasource.url=jdbc:h2:mem:readingimage;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"})
class ReadingImageTest {

    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F', 0, 1};
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 'I', 'H', 'D', 'R'};
    private static final byte[] WEBP = {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P', '8', ' '};

    @Autowired
    MockMvc mvc;

    private MockHttpSession admin() throws Exception {
        return login(mvc, "admin", "password-di-prova-1");
    }

    private static String b64(byte[] b) {
        return Base64.getEncoder().encodeToString(b);
    }

    private String payload(String mime, String data) {
        return "{\"mime\":\"" + mime + "\",\"data\":\"" + data + "\"}";
    }

    @Test
    void immagini_valide_restituiscono_il_testo_in_modalita_dimostrativa() throws Exception {
        var s = admin();
        for (var e : new Object[][]{{"image/jpeg", JPEG}, {"image/png", PNG}, {"image/webp", WEBP}}) {
            mvc.perform(post("/api/reading/extract").session(s).with(csrf()).contentType("application/json")
                            .content(payload((String) e[0], b64((byte[]) e[1]))))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.simulated", is(true)))
                    .andExpect(jsonPath("$.truncated", is(false)))
                    .andExpect(jsonPath("$.text", containsString("demo text")))
                    .andExpect(jsonPath("$.noteIt", containsString("Demo")));
        }
    }

    @Test
    void formati_firme_e_dimensioni_non_validi_sono_rifiutati() throws Exception {
        var s = admin();
        // SVG e PDF non sono ammessi
        mvc.perform(post("/api/reading/extract").session(s).with(csrf()).contentType("application/json")
                        .content(payload("image/svg+xml", b64("<svg onload=alert(1)/>".getBytes()))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message", containsString("Formato non ammesso")));
        mvc.perform(post("/api/reading/extract").session(s).with(csrf()).contentType("application/json")
                        .content(payload("application/pdf", b64(JPEG))))
                .andExpect(status().isBadRequest());
        // il formato dichiarato deve corrispondere ai primi byte del file
        mvc.perform(post("/api/reading/extract").session(s).with(csrf()).contentType("application/json")
                        .content(payload("image/png", b64(JPEG))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message", containsString("PNG")));
        mvc.perform(post("/api/reading/extract").session(s).with(csrf()).contentType("application/json")
                        .content(payload("image/jpeg", b64("not an image at all".getBytes()))))
                .andExpect(status().isBadRequest());
        // base64 non valido, dati vuoti, corpo senza campi
        mvc.perform(post("/api/reading/extract").session(s).with(csrf()).contentType("application/json")
                        .content(payload("image/jpeg", "@@@non-base64@@@")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message", containsString("non valida")));
        mvc.perform(post("/api/reading/extract").session(s).with(csrf()).contentType("application/json")
                        .content(payload("image/jpeg", "")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/reading/extract").session(s).with(csrf()).contentType("application/json")
                        .content("{}"))
                .andExpect(status().isBadRequest());
        // troppo grande: un file con la firma giusta ma oltre il limite
        byte[] big = new byte[7 * 1024 * 1024];
        System.arraycopy(JPEG, 0, big, 0, JPEG.length);
        mvc.perform(post("/api/reading/extract").session(s).with(csrf()).contentType("application/json")
                        .content(payload("image/jpeg", b64(big))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message", containsString("troppo grande")));
    }

    @Test
    void richiede_il_login_e_rispetta_il_tetto_di_consumo() throws Exception {
        mvc.perform(post("/api/reading/extract").with(csrf()).contentType("application/json")
                        .content(payload("image/jpeg", b64(JPEG))))
                .andExpect(status().isUnauthorized());

        var s = admin();
        mvc.perform(post("/api/reading/extract").session(s).with(csrf()).contentType("application/json")
                .content(payload("image/jpeg", b64(JPEG)))).andExpect(status().isOk());
        try {
            // il tetto è già raggiunto con le chiamate fatte finora
            mvc.perform(put("/api/admin/limits").session(s).with(csrf()).contentType("application/json")
                    .content("{\"maxCalls\":1,\"maxCostUsd\":0}")).andExpect(status().isOk());
            mvc.perform(post("/api/reading/extract").session(s).with(csrf()).contentType("application/json")
                            .content(payload("image/jpeg", b64(JPEG))))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.message", containsString("Impostazioni")));
        } finally {
            mvc.perform(put("/api/admin/limits").session(s).with(csrf()).contentType("application/json")
                    .content("{\"maxCalls\":0,\"maxCostUsd\":0}")).andExpect(status().isOk());
        }
    }
}
