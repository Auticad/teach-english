package io.github.auticad.teachenglish.auth;

import io.github.auticad.teachenglish.common.ApiException;

public final class PasswordPolicy {

    public static final int MIN_LENGTH = 10;

    private PasswordPolicy() {
    }

    /** Almeno 10 caratteri, non uguale al nome utente. Nessuna regola su maiuscole o simboli: conta la lunghezza. */
    public static void check(String password, String username) {
        if (password == null || password.length() < MIN_LENGTH) {
            throw ApiException.badRequest("La password deve avere almeno " + MIN_LENGTH + " caratteri.");
        }
        if (username != null && password.equalsIgnoreCase(username)) {
            throw ApiException.badRequest("La password non può coincidere con il nome utente.");
        }
    }
}
