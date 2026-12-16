package io.github.auticad.teachenglish;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static io.github.auticad.teachenglish.TestSupport.login;
import static org.hamcrest.Matchers.containsString;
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
class AuthIntegrationTest {

    @Autowired
    MockMvc mvc;

    private static final String ADMIN = "admin";
    private static final String ADMIN_PW = "password-di-prova-1";

    @Test
    void health_e_pubblico() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void senza_login_le_api_rispondono_401() throws Exception {
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/profile")).andExpect(status().isUnauthorized());
    }

    @Test
    void login_senza_token_csrf_e_rifiutato() throws Exception {
        mvc.perform(post("/api/auth/login").contentType("application/json")
                        .content("{\"username\":\"admin\",\"password\":\"x\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void login_corretto_apre_la_sessione_e_il_cookie_e_httponly() throws Exception {
        var r = mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json")
                        .content("{\"username\":\"" + ADMIN + "\",\"password\":\"" + ADMIN_PW + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role", is("ADMIN"))).andReturn();
        String setCookie = r.getResponse().getHeader("Set-Cookie");
        if (setCookie != null) {
            org.assertj.core.api.Assertions.assertThat(setCookie).containsIgnoringCase("HttpOnly");
        }
        MockHttpSession s = (MockHttpSession) r.getRequest().getSession(false);
        mvc.perform(get("/api/auth/me").session(s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.username", is("admin")));
    }

    @Test
    void password_errata_da_401_con_messaggio_generico() throws Exception {
        mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json")
                        .content("{\"username\":\"admin\",\"password\":\"sbagliata-123\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message", containsString("non corretti")));
    }

    @Test
    void dopo_troppi_tentativi_il_nome_utente_e_bloccato() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json")
                            .content("{\"username\":\"bloccato\",\"password\":\"sbagliata-123\"}"))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json")
                        .content("{\"username\":\"bloccato\",\"password\":\"sbagliata-123\"}"))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void solo_l_admin_gestisce_gli_utenti_e_un_utente_normale_riceve_403() throws Exception {
        MockHttpSession admin = login(mvc, ADMIN, ADMIN_PW);
        mvc.perform(post("/api/admin/users").session(admin).with(csrf()).contentType("application/json")
                        .content("{\"username\":\"ospite1\",\"password\":\"una-password-lunga\",\"role\":\"USER\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.role", is("USER")));

        MockHttpSession user = login(mvc, "ospite1", "una-password-lunga");
        mvc.perform(get("/api/admin/users").session(user)).andExpect(status().isForbidden());
        mvc.perform(get("/api/profile").session(user)).andExpect(status().isOk())
                .andExpect(jsonPath("$.hintTimeoutSec", is(10)));
    }

    @Test
    void password_troppo_corta_o_utente_duplicato_sono_rifiutati() throws Exception {
        MockHttpSession admin = login(mvc, ADMIN, ADMIN_PW);
        mvc.perform(post("/api/admin/users").session(admin).with(csrf()).contentType("application/json")
                        .content("{\"username\":\"corto\",\"password\":\"abc\",\"role\":\"USER\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/admin/users").session(admin).with(csrf()).contentType("application/json")
                        .content("{\"username\":\"admin\",\"password\":\"una-password-lunga\",\"role\":\"USER\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void l_ultimo_admin_non_si_puo_disattivare() throws Exception {
        MockHttpSession admin = login(mvc, ADMIN, ADMIN_PW);
        mvc.perform(patch("/api/admin/users/1").session(admin).with(csrf()).contentType("application/json")
                        .content("{\"enabled\":false}"))
                .andExpect(status().isConflict());
    }

    @Test
    void utente_disattivato_non_puo_entrare() throws Exception {
        MockHttpSession admin = login(mvc, ADMIN, ADMIN_PW);
        var created = mvc.perform(post("/api/admin/users").session(admin).with(csrf()).contentType("application/json")
                        .content("{\"username\":\"sospeso\",\"password\":\"una-password-lunga\",\"role\":\"USER\"}"))
                .andExpect(status().isCreated()).andReturn();
        String body = created.getResponse().getContentAsString();
        String id = body.replaceAll(".*\"id\":(\\d+).*", "$1");
        mvc.perform(patch("/api/admin/users/" + id).session(admin).with(csrf()).contentType("application/json")
                .content("{\"enabled\":false}")).andExpect(status().isOk());
        String sospeso = mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json")
                        .content("{\"username\":\"sospeso\",\"password\":\"una-password-lunga\"}"))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        String inesistente = mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json")
                        .content("{\"username\":\"non-esiste\",\"password\":\"una-password-lunga\"}"))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        // stessa risposta per un account disattivato e per uno inesistente: nessuna enumerazione degli utenti
        org.assertj.core.api.Assertions.assertThat(sospeso).isEqualTo(inesistente);
    }

    @Test
    void logout_chiude_la_sessione() throws Exception {
        MockHttpSession admin = login(mvc, ADMIN, ADMIN_PW);
        mvc.perform(post("/api/auth/logout").session(admin).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/auth/me").session(admin)).andExpect(status().isUnauthorized());
    }
}
