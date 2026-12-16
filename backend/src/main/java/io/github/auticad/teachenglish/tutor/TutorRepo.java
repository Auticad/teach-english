package io.github.auticad.teachenglish.tutor;

import io.github.auticad.teachenglish.tutor.TutorDtos.Correction;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Repository
public class TutorRepo {

    public record SessionRow(long id, long userId, String mode, String topic, String target, int levelStart,
                             String status, String queueIds, int queuePos, int followups, OffsetDateTime startedAt,
                             OffsetDateTime endedAt, String debriefJson, String summaryMd, String sourceText,
                             String questionsJson) {
    }

    public record TurnRow(long id, long sessionId, int seq, String role, String text, String inputMode,
                          Double sttConfidence, Long latencyMs, Integer hintLevel, Long questionId,
                          String analysisStatus, String analysisJson) {
    }

    private final JdbcClient jdbc;

    public TutorRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static SessionRow session(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new SessionRow(rs.getLong("id"), rs.getLong("user_id"), rs.getString("mode"), rs.getString("topic"),
                rs.getString("target"), rs.getInt("level_start"), rs.getString("status"), rs.getString("queue_ids"),
                rs.getInt("queue_pos"), rs.getInt("followups"), rs.getObject("started_at", OffsetDateTime.class),
                rs.getObject("ended_at", OffsetDateTime.class), rs.getString("debrief_json"),
                rs.getString("summary_md"), rs.getString("source_text"), rs.getString("questions_json"));
    }

    private static TurnRow turn(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new TurnRow(rs.getLong("id"), rs.getLong("session_id"), rs.getInt("seq"), rs.getString("role"),
                rs.getString("text"), rs.getString("input_mode"), (Double) rs.getObject("stt_confidence"),
                (Long) rs.getObject("latency_ms"), (Integer) rs.getObject("hint_level"),
                (Long) rs.getObject("question_id"), rs.getString("analysis_status"), rs.getString("analysis_json"));
    }

    public long createSession(long userId, String mode, String topic, String target, int level, String queueIds) {
        var keys = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO tutor_session (user_id, mode, topic, target, level_start, queue_ids)
                        VALUES (:u, :m, :t, :g, :l, :q)""")
                .param("u", userId).param("m", mode).param("t", topic).param("g", target).param("l", level)
                .param("q", queueIds).update(keys, "id");
        return keys.getKey().longValue();
    }

    /** Lezione di lettura: il testo e le domande (JSON, elenco di stringhe) restano salvati con la lezione. */
    public long createReadingSession(long userId, String topic, int level, String sourceText, String questionsJson) {
        var keys = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO tutor_session (user_id, mode, topic, level_start, source_text, questions_json)
                        VALUES (:u, 'READING', :t, :l, :x, :q)""")
                .param("u", userId).param("t", topic).param("l", level).param("x", sourceText)
                .param("q", questionsJson).update(keys, "id");
        return keys.getKey().longValue();
    }

    public Optional<SessionRow> findSession(long id, long userId) {
        return jdbc.sql("SELECT * FROM tutor_session WHERE id = :id AND user_id = :u").param("id", id)
                .param("u", userId).query(TutorRepo::session).optional();
    }

    public List<SessionRow> listSessions(long userId, int limit) {
        return jdbc.sql("SELECT * FROM tutor_session WHERE user_id = :u ORDER BY started_at DESC, id DESC LIMIT :l")
                .param("u", userId).param("l", limit).query(TutorRepo::session).list();
    }

    /**
     * Filtri della ricerca nelle lezioni. Tutti facoltativi; quelli presenti si combinano con AND.
     * {@code from} e {@code to} sono istanti già calcolati dal servizio (inizio incluso, fine esclusa).
     */
    public record SessionFilter(OffsetDateTime from, OffsetDateTime to, String mode, String context, String status,
                                String q) {
    }

    /** Elenco, dal più recente, delle lezioni dell'utente che rispettano i filtri. */
    public List<SessionRow> searchSessions(long userId, SessionFilter f, int limit) {
        var sql = new StringBuilder("SELECT s.* FROM tutor_session s WHERE s.user_id = :u");
        var params = new java.util.LinkedHashMap<String, Object>();
        params.put("u", userId);
        if (f.from() != null) {
            sql.append(" AND s.started_at >= :from");
            params.put("from", f.from());
        }
        if (f.to() != null) {
            sql.append(" AND s.started_at < :to");
            params.put("to", f.to());
        }
        if (f.mode() != null) {
            sql.append(" AND s.mode = :mode");
            params.put("mode", f.mode());
        }
        if (f.status() != null) {
            sql.append(" AND s.status = :status");
            params.put("status", f.status());
        }
        if (f.context() != null) {
            sql.append(" AND (s.topic = :ctx OR s.target = :ctx)");
            params.put("ctx", f.context());
        }
        if (f.q() != null) {
            // ogni parola deve comparire in almeno un punto della lezione (AND tra parole, OR tra i campi)
            int n = 0;
            for (String word : f.q().toLowerCase(Locale.ROOT).trim().split("\\s+")) {
                if (word.isBlank()) {
                    continue;
                }
                String k = "w" + n++;
                params.put(k, "%" + word.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
                sql.append(" AND (lower(coalesce(s.summary_md, '')) LIKE :").append(k).append(" ESCAPE '!'")
                        .append(" OR lower(coalesce(s.topic, '')) LIKE :").append(k).append(" ESCAPE '!'")
                        .append(" OR lower(coalesce(s.source_text, '')) LIKE :").append(k).append(" ESCAPE '!'")
                        .append(" OR lower(coalesce(s.target, '')) LIKE :").append(k).append(" ESCAPE '!'")
                        .append(" OR EXISTS (SELECT 1 FROM turn t WHERE t.session_id = s.id AND lower(t.text) LIKE :")
                        .append(k).append(" ESCAPE '!')")
                        .append(" OR EXISTS (SELECT 1 FROM correction c WHERE c.session_id = s.id AND (")
                        .append("lower(c.original) LIKE :").append(k).append(" ESCAPE '!'")
                        .append(" OR lower(c.corrected) LIKE :").append(k).append(" ESCAPE '!'")
                        .append(" OR lower(coalesce(c.explanation_it, '')) LIKE :").append(k).append(" ESCAPE '!')))");
            }
        }
        sql.append(" ORDER BY s.started_at DESC, s.id DESC LIMIT :limit");
        params.put("limit", limit);
        var spec = jdbc.sql(sql.toString());
        for (var e : params.entrySet()) {
            spec = spec.param(e.getKey(), e.getValue());
        }
        return spec.query(TutorRepo::session).list();
    }

    /** Argomenti e strutture grammaticali già usati dall'utente: alimentano il filtro «contesto». */
    public List<String> contexts(long userId) {
        var out = new ArrayList<String>();
        out.addAll(jdbc.sql("SELECT DISTINCT target FROM tutor_session WHERE user_id = :u AND target IS NOT NULL "
                + "AND target <> '' ORDER BY target").param("u", userId).query(String.class).list());
        for (String t : jdbc.sql("SELECT DISTINCT topic FROM tutor_session WHERE user_id = :u AND topic IS NOT NULL "
                + "AND topic <> '' ORDER BY topic").param("u", userId).query(String.class).list()) {
            if (!out.contains(t)) {
                out.add(t);
            }
        }
        return out;
    }

    public void advance(long sessionId, int queuePos, int followups) {
        jdbc.sql("UPDATE tutor_session SET queue_pos = :p, followups = :f WHERE id = :id").param("p", queuePos)
                .param("f", followups).param("id", sessionId).update();
    }

    public void endSession(long sessionId, String debriefJson, String summaryMd) {
        jdbc.sql("""
                        UPDATE tutor_session SET status = 'ENDED', ended_at = CURRENT_TIMESTAMP, debrief_json = :d,
                               summary_md = :s WHERE id = :id""")
                .param("d", debriefJson).param("s", summaryMd).param("id", sessionId).update();
    }

    public void deleteSession(long sessionId) {
        jdbc.sql("DELETE FROM tutor_session WHERE id = :id").param("id", sessionId).update();
    }

    public int nextSeq(long sessionId) {
        return jdbc.sql("SELECT COALESCE(MAX(seq), 0) + 1 FROM turn WHERE session_id = :s").param("s", sessionId)
                .query(Integer.class).single();
    }

    public long addTurn(long sessionId, String role, String text, String inputMode, Double stt, Long latency,
                        Integer hintLevel, Long questionId, String analysisStatus) {
        var keys = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO turn (session_id, seq, role, text, input_mode, stt_confidence, latency_ms, hint_level,
                                          question_id, analysis_status)
                        VALUES (:s, :seq, :r, :t, :im, :stt, :lat, :h, :q, :as)""")
                .param("s", sessionId).param("seq", nextSeq(sessionId)).param("r", role).param("t", text)
                .param("im", inputMode).param("stt", stt).param("lat", latency).param("h", hintLevel)
                .param("q", questionId).param("as", analysisStatus).update(keys, "id");
        return keys.getKey().longValue();
    }

    public Optional<TurnRow> findTurn(long turnId, long sessionId) {
        return jdbc.sql("SELECT * FROM turn WHERE id = :id AND session_id = :s").param("id", turnId)
                .param("s", sessionId).query(TutorRepo::turn).optional();
    }

    public List<TurnRow> turns(long sessionId) {
        return jdbc.sql("SELECT * FROM turn WHERE session_id = :s ORDER BY seq").param("s", sessionId)
                .query(TutorRepo::turn).list();
    }

    public void setAnalysis(long turnId, String status, String json) {
        jdbc.sql("UPDATE turn SET analysis_status = :s, analysis_json = :j WHERE id = :id").param("s", status)
                .param("j", json).param("id", turnId).update();
    }

    public void addCorrection(long turnId, long sessionId, Correction c) {
        jdbc.sql("""
                        INSERT INTO correction (turn_id, session_id, category, original, corrected, explanation_it, severity)
                        VALUES (:t, :s, :c, :o, :k, :e, :v)""")
                .param("t", turnId).param("s", sessionId).param("c", cut(c.category(), 20, "OTHER"))
                .param("o", cut(c.original(), 500, "")).param("k", cut(c.corrected(), 500, ""))
                .param("e", cut(c.explanationIt(), 800, null))
                .param("v", "MAJOR".equalsIgnoreCase(c.severity()) ? "MAJOR" : "MINOR").update();
    }

    private static String cut(String s, int max, String def) {
        if (s == null || s.isBlank()) {
            return def;
        }
        return s.length() > max ? s.substring(0, max) : s;
    }

    public List<Correction> corrections(long sessionId) {
        return jdbc.sql("SELECT * FROM correction WHERE session_id = :s ORDER BY id").param("s", sessionId)
                .query((rs, i) -> new Correction(rs.getString("category"), rs.getString("original"),
                        rs.getString("corrected"), rs.getString("explanation_it"), rs.getString("severity")))
                .list();
    }
}
