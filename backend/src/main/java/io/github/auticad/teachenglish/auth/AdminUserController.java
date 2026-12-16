package io.github.auticad.teachenglish.auth;

import io.github.auticad.teachenglish.common.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Gestione utenti riservata all'amministratore: non c'è registrazione pubblica. */
@RestController
@RequestMapping("/api/admin/users")
public class AdminUserController {

    public record UserView(long id, String username, String displayName, String role, boolean enabled) {
    }

    public record CreateUser(@NotBlank @Size(min = 3, max = 60) @Pattern(regexp = "[A-Za-z0-9._-]+") String username,
                             @Size(max = 100) String displayName,
                             @NotBlank @Size(max = 200) String password,
                             @Pattern(regexp = "ADMIN|USER") String role) {
    }

    public record UpdateUser(Boolean enabled, @Size(max = 200) String newPassword) {
    }

    private final UserRepo users;
    private final PasswordEncoder encoder;
    private final CurrentUser currentUser;

    public AdminUserController(UserRepo users, PasswordEncoder encoder, CurrentUser currentUser) {
        this.users = users;
        this.encoder = encoder;
        this.currentUser = currentUser;
    }

    private static UserView view(UserRepo.UserRow u) {
        return new UserView(u.id(), u.username(), u.displayName(), u.role(), u.enabled());
    }

    @GetMapping
    List<UserView> list() {
        return users.findAll().stream().map(AdminUserController::view).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    UserView create(@Valid @RequestBody CreateUser body) {
        if (users.findByUsername(body.username()).isPresent()) {
            throw ApiException.conflict("Esiste già un utente con questo nome.");
        }
        PasswordPolicy.check(body.password(), body.username());
        String role = body.role() == null ? "USER" : body.role();
        long id = users.insert(body.username(), encoder.encode(body.password()), role, body.displayName());
        return view(users.findById(id).orElseThrow());
    }

    @PatchMapping("/{id}")
    UserView update(@PathVariable long id, @Valid @RequestBody UpdateUser body) {
        var target = users.findById(id).orElseThrow(() -> ApiException.notFound("Utente"));
        if (body.enabled() != null) {
            boolean last = "ADMIN".equals(target.role()) && users.countByRole("ADMIN") <= 1;
            if (!body.enabled() && (id == currentUser.id() || last)) {
                throw ApiException.conflict("Non puoi disattivare te stesso o l'ultimo amministratore.");
            }
            users.setEnabled(id, body.enabled());
        }
        if (body.newPassword() != null && !body.newPassword().isBlank()) {
            PasswordPolicy.check(body.newPassword(), target.username());
            users.setPassword(id, encoder.encode(body.newPassword()));
        }
        return view(users.findById(id).orElseThrow());
    }

    @GetMapping("/count")
    Map<String, Long> count() {
        return Map.of("admins", users.countByRole("ADMIN"), "users", users.countByRole("USER"));
    }
}
