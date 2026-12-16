package io.github.auticad.teachenglish.profile;

import io.github.auticad.teachenglish.auth.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Preferenze di studio e di voce dell'utente (una riga per utente in learner_profile). */
@RestController
@RequestMapping("/api/profile")
public class ProfileController {

    public record ProfileView(int level, int hintTimeoutSec, String hintMode, double ttsRate, int autoSendMs,
                              boolean listenWhileSpeaking, String feedbackMode) {
    }

    public record ProfileUpdate(@Min(1) @Max(5) int level,
                                @Min(5) @Max(60) int hintTimeoutSec,
                                @Pattern(regexp = "AUTO|BUTTON") String hintMode,
                                @DecimalMin("0.5") @DecimalMax("1.5") double ttsRate,
                                @Min(0) @Max(10000) int autoSendMs,
                                boolean listenWhileSpeaking,
                                @Pattern(regexp = "MIXED|ENGLISH|ITALIAN") String feedbackMode) {
    }

    private final JdbcClient jdbc;
    private final CurrentUser currentUser;

    public ProfileController(JdbcClient jdbc, CurrentUser currentUser) {
        this.jdbc = jdbc;
        this.currentUser = currentUser;
    }

    public ProfileView load(long userId) {
        return jdbc.sql("SELECT * FROM learner_profile WHERE user_id = :u").param("u", userId)
                .query((rs, i) -> new ProfileView(rs.getInt("level"), rs.getInt("hint_timeout_sec"),
                        rs.getString("hint_mode"), rs.getDouble("tts_rate"), rs.getInt("auto_send_ms"),
                        rs.getBoolean("listen_while_speaking"), rs.getString("feedback_mode")))
                .optional().orElseGet(() -> {
                    jdbc.sql("INSERT INTO learner_profile (user_id) VALUES (:u)").param("u", userId).update();
                    return load(userId);
                });
    }

    @GetMapping
    ProfileView get() {
        return load(currentUser.id());
    }

    @PutMapping
    ProfileView update(@Valid @RequestBody ProfileUpdate b) {
        long uid = currentUser.id();
        load(uid); // garantisce che la riga esista
        jdbc.sql("""
                        UPDATE learner_profile SET level = :l, hint_timeout_sec = :t, hint_mode = :m, tts_rate = :r,
                               auto_send_ms = :a, listen_while_speaking = :w, feedback_mode = :f WHERE user_id = :u""")
                .param("l", b.level()).param("t", b.hintTimeoutSec()).param("m", b.hintMode()).param("r", b.ttsRate())
                .param("a", b.autoSendMs()).param("w", b.listenWhileSpeaking()).param("f", b.feedbackMode())
                .param("u", uid).update();
        return load(uid);
    }
}
