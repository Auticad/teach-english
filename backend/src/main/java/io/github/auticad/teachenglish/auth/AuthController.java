package io.github.auticad.teachenglish.auth;

import io.github.auticad.teachenglish.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    public record LoginRequest(@NotBlank @Size(max = 60) String username, @NotBlank @Size(max = 200) String password) {
    }

    public record ChangePasswordRequest(@NotBlank String currentPassword, @NotBlank @Size(max = 200) String newPassword) {
    }

    public record MeResponse(long id, String username, String displayName, String role) {
    }

    private static final String GENERIC_FAILURE = "Nome utente o password non corretti.";

    private final AuthenticationManager authManager;
    private final SecurityContextRepository contextRepository;
    private final LoginThrottle throttle;
    private final CurrentUser currentUser;
    private final UserRepo users;
    private final PasswordEncoder encoder;

    public AuthController(AuthenticationManager authManager, SecurityContextRepository contextRepository,
                          LoginThrottle throttle, CurrentUser currentUser, UserRepo users, PasswordEncoder encoder) {
        this.authManager = authManager;
        this.contextRepository = contextRepository;
        this.throttle = throttle;
        this.currentUser = currentUser;
        this.users = users;
        this.encoder = encoder;
    }

    /** Serve solo a far scrivere il cookie XSRF-TOKEN prima del primo POST (il filtro lo fa a ogni richiesta). */
    @GetMapping("/csrf")
    ResponseEntity<Void> csrf() {
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/login")
    MeResponse login(@Valid @RequestBody LoginRequest body, HttpServletRequest request, HttpServletResponse response) {
        if (throttle.isLocked(body.username())) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                    "Troppi tentativi falliti. Riprova tra qualche minuto.");
        }
        Authentication auth;
        try {
            auth = authManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(body.username().trim(), body.password()));
        } catch (DisabledException | BadCredentialsException e) {
            // un account disattivato dà la stessa risposta di una password errata: Spring controlla lo stato prima
            // della password, quindi un messaggio diverso rivelerebbe a chiunque quali utenti esistono

            throttle.recordFailure(body.username());
            throw new ApiException(HttpStatus.UNAUTHORIZED, GENERIC_FAILURE);
        } catch (AuthenticationException e) {
            throttle.recordFailure(body.username());
            throw new ApiException(HttpStatus.UNAUTHORIZED, GENERIC_FAILURE);
        }
        throttle.recordSuccess(body.username());

        // nuova sessione dopo il login (difesa contro la fissazione di sessione)
        HttpSession existing = request.getSession(false);
        if (existing != null) {
            request.changeSessionId();
        } else {
            request.getSession(true);
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, request, response);

        var u = users.findByUsername(auth.getName()).orElseThrow();
        return new MeResponse(u.id(), u.username(), u.displayName(), u.role());
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    MeResponse me() {
        var u = currentUser.get();
        return new MeResponse(u.id(), u.username(), u.displayName(), u.role());
    }

    @PostMapping("/password")
    Map<String, String> changePassword(@Valid @RequestBody ChangePasswordRequest body) {
        var u = currentUser.get();
        if (!encoder.matches(body.currentPassword(), u.passwordHash())) {
            throw ApiException.badRequest("La password attuale non è corretta.");
        }
        PasswordPolicy.check(body.newPassword(), u.username());
        users.setPassword(u.id(), encoder.encode(body.newPassword()));
        return Map.of("message", "Password aggiornata.");
    }
}
