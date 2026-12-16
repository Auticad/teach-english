package io.github.auticad.teachenglish.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.ZoneId;

/** Impostazioni dell'applicazione (prefisso «app» in application.yaml). */
@ConfigurationProperties(prefix = "app")
public record AppProperties(Admin admin, Ai ai, Security security, @DefaultValue("Europe/Rome") ZoneId timezone) {

    public record Admin(@DefaultValue("admin") String username, @DefaultValue("") String password) {
    }

    /**
     * Tetti di sicurezza sul consumo del modello. Sono valori iniziali: l'amministratore li cambia dalle Impostazioni
     * (tabella app_setting). 0 = nessun tetto.
     */
    public record Ai(@DefaultValue("200") int defaultDailyMaxCalls,
                     @DefaultValue("2") double defaultDailyMaxCostUsd,
                     @DefaultValue("0.10") double priceInPerMillionUsd,
                     @DefaultValue("0.50") double priceOutPerMillionUsd,
                     @DefaultValue("false") boolean syncAnalysis,
                     @DefaultValue("openai") String provider) {
    }

    public record Security(@DefaultValue("5") int maxFailedLogins, @DefaultValue("10") int lockoutMinutes) {
    }
}
