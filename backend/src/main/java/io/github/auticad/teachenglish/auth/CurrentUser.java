package io.github.auticad.teachenglish.auth;

import io.github.auticad.teachenglish.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** Utente della richiesta corrente, letto dalla sessione di Spring Security. */
@Component
public class CurrentUser {

    private final UserRepo users;

    public CurrentUser(UserRepo users) {
        this.users = users;
    }

    public UserRepo.UserRow get() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getPrincipal())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Accesso richiesto.");
        }
        return users.findByUsername(auth.getName()).orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED,
                "Accesso richiesto."));
    }

    public long id() {
        return get().id();
    }
}
