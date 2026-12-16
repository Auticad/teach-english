package io.github.auticad.teachenglish;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Contesto separato (proprietà diversa = chiave di cache diversa) e senza csrf(): quel post-processor sostituisce
 * in modo permanente il repository CSRF del filtro condiviso, e il cookie non verrebbe più scritto.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "spring.application.name=csrf-cookie-test")
class CsrfCookieTest {

    @Autowired
    MockMvc mvc;

    @Test
    void la_prima_richiesta_scrive_il_cookie_xsrf_leggibile_dal_frontend() throws Exception {
        mvc.perform(get("/api/auth/csrf")).andExpect(status().isNoContent())
                .andExpect(header().stringValues("Set-Cookie", hasItem(startsWith("XSRF-TOKEN="))));
    }
}
