package io.github.auticad.teachenglish.auth;

import io.github.auticad.teachenglish.config.AppProperties;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Blocca per qualche minuto un nome utente dopo troppi accessi falliti di fila (in memoria: si azzera al riavvio).
 * Serve contro i tentativi a ripetizione; non sostituisce una password robusta.
 */
@Component
public class LoginThrottle {

    private record Attempts(int failures, Instant lockedUntil) {
    }

    private final ConcurrentHashMap<String, Attempts> state = new ConcurrentHashMap<>();
    private final AppProperties.Security cfg;
    private final Clock clock;

    public LoginThrottle(AppProperties props, Clock clock) {
        this.cfg = props.security();
        this.clock = clock;
    }

    private static String key(String username) {
        return username == null ? "" : username.trim().toLowerCase();
    }

    public boolean isLocked(String username) {
        Attempts a = state.get(key(username));
        return a != null && a.lockedUntil() != null && a.lockedUntil().isAfter(clock.instant());
    }

    public void recordFailure(String username) {
        state.merge(key(username), new Attempts(1, null), (old, ignored) -> {
            boolean expired = old.lockedUntil() != null && !old.lockedUntil().isAfter(clock.instant());
            int n = (expired ? 0 : old.failures()) + 1;
            Instant until = n >= cfg.maxFailedLogins() ? clock.instant().plusSeconds(cfg.lockoutMinutes() * 60L) : null;
            return new Attempts(n, until);
        });
    }

    public void recordSuccess(String username) {
        state.remove(key(username));
    }
}
