package io.github.auticad.teachenglish.config;

import io.github.auticad.teachenglish.auth.PasswordPolicy;
import io.github.auticad.teachenglish.auth.UserRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;

/** Al primo avvio crea l'amministratore, se nel database non ce n'è già uno. */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);
    private static final String ALPHABET = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final UserRepo users;
    private final PasswordEncoder encoder;
    private final AppProperties props;

    public AdminBootstrap(UserRepo users, PasswordEncoder encoder, AppProperties props) {
        this.users = users;
        this.encoder = encoder;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (users.countByRole("ADMIN") > 0) {
            return;
        }
        String username = props.admin().username();
        String password = props.admin().password();
        boolean generated = password == null || password.isBlank();
        if (generated) {
            var rnd = new SecureRandom();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 16; i++) {
                sb.append(ALPHABET.charAt(rnd.nextInt(ALPHABET.length())));
            }
            password = sb.toString();
        } else {
            PasswordPolicy.check(password, username);
        }
        users.insert(username, encoder.encode(password), "ADMIN", "Amministratore");
        if (generated) {
            log.warn("Creato l'amministratore '{}' con una password casuale: {}  (cambiala dopo il primo accesso)",
                    username, password);
        } else {
            log.info("Creato l'amministratore '{}'.", username);
        }
    }
}
