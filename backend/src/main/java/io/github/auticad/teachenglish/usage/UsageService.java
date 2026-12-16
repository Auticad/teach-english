package io.github.auticad.teachenglish.usage;

import io.github.auticad.teachenglish.common.ApiException;
import io.github.auticad.teachenglish.config.AppProperties;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * Registra ogni chiamata al modello e applica un unico tetto di sicurezza, non un limite di studio: serve a fermare
 * un consumo fuori controllo (un errore, un ciclo), non a razionare le lezioni. Il tetto vale per l'insieme degli utenti,
 * si regola dalle Impostazioni e 0 significa «nessun tetto».
 */
@Service
public class UsageService {

    public static final String KEY_MAX_CALLS = "daily_max_calls";
    public static final String KEY_MAX_COST = "daily_max_cost_usd";

    public record Today(int calls, double costUsd, int tokensIn, int tokensOut, int maxCalls, double maxCostUsd,
                        boolean simulatedOnly) {
    }

    private final JdbcClient jdbc;
    private final AppProperties props;
    private final Clock clock;

    public UsageService(JdbcClient jdbc, AppProperties props, Clock clock) {
        this.jdbc = jdbc;
        this.props = props;
        this.clock = clock;
    }

    public int maxCalls() {
        return jdbc.sql("SELECT setting_value FROM app_setting WHERE setting_key = :k").param("k", KEY_MAX_CALLS)
                .query(String.class).optional().map(Integer::parseInt).orElse(props.ai().defaultDailyMaxCalls());
    }

    public double maxCostUsd() {
        return jdbc.sql("SELECT setting_value FROM app_setting WHERE setting_key = :k").param("k", KEY_MAX_COST)
                .query(String.class).optional().map(Double::parseDouble).orElse(props.ai().defaultDailyMaxCostUsd());
    }

    public void saveLimits(int maxCalls, double maxCostUsd) {
        upsert(KEY_MAX_CALLS, Integer.toString(maxCalls));
        upsert(KEY_MAX_COST, Double.toString(maxCostUsd));
    }

    private void upsert(String key, String value) {
        int n = jdbc.sql("UPDATE app_setting SET setting_value = :v WHERE setting_key = :k").param("v", value)
                .param("k", key).update();
        if (n == 0) {
            jdbc.sql("INSERT INTO app_setting (setting_key, setting_value) VALUES (:k, :v)").param("k", key)
                    .param("v", value).update();
        }
    }

    private OffsetDateTime startOfDay() {
        ZoneId zone = props.timezone();
        return ZonedDateTime.now(clock.withZone(zone)).toLocalDate().atStartOfDay(zone).toOffsetDateTime();
    }

    public Today today() {
        var start = startOfDay();
        return jdbc.sql("""
                        SELECT COUNT(*) AS n, COALESCE(SUM(cost_usd), 0) AS c, COALESCE(SUM(tokens_in), 0) AS ti,
                               COALESCE(SUM(tokens_out), 0) AS tout, COALESCE(MIN(CASE WHEN simulated THEN 1 ELSE 0 END), 1) AS sim
                        FROM usage_log WHERE created_at >= :s""").param("s", start)
                .query((rs, i) -> new Today(rs.getInt("n"), rs.getBigDecimal("c").doubleValue(), rs.getInt("ti"),
                        rs.getInt("tout"), maxCalls(), maxCostUsd(), rs.getInt("n") > 0 && rs.getInt("sim") == 1))
                .single();
    }

    /** Da chiamare prima di ogni richiesta al modello: se il tetto è raggiunto risponde 429 con un messaggio chiaro. */
    public void assertAllowed() {
        Today t = today();
        if (t.maxCalls() > 0 && t.calls() >= t.maxCalls()) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Tetto di sicurezza giornaliero raggiunto ("
                    + t.maxCalls() + " chiamate). Puoi alzarlo dalle Impostazioni.");
        }
        if (t.maxCostUsd() > 0 && t.costUsd() >= t.maxCostUsd()) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Tetto di spesa giornaliero raggiunto ("
                    + t.maxCostUsd() + " USD stimati). Puoi alzarlo dalle Impostazioni.");
        }
    }

    public BigDecimal estimateCost(int tokensIn, int tokensOut) {
        double usd = tokensIn * props.ai().priceInPerMillionUsd() / 1_000_000.0
                + tokensOut * props.ai().priceOutPerMillionUsd() / 1_000_000.0;
        return BigDecimal.valueOf(usd).setScale(5, RoundingMode.HALF_UP);
    }

    public void record(long userId, String kind, int tokensIn, int tokensOut, boolean simulated) {
        BigDecimal cost = simulated ? BigDecimal.ZERO.setScale(5) : estimateCost(tokensIn, tokensOut);
        jdbc.sql("""
                        INSERT INTO usage_log (user_id, kind, tokens_in, tokens_out, cost_usd, simulated)
                        VALUES (:u, :k, :ti, :to, :c, :s)""")
                .param("u", userId).param("k", kind).param("ti", tokensIn).param("to", tokensOut).param("c", cost)
                .param("s", simulated).update();
    }
}
