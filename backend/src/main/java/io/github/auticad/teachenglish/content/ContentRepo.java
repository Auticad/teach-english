package io.github.auticad.teachenglish.content;

import io.github.auticad.teachenglish.importer.ParsedItem;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Repository
public class ContentRepo {

    public record Item(long id, String kind, String subtype, String term, String translation, String example,
                       String extra, String topic, String target, int level, String status, String confidence,
                       String sourceRef) {
    }

    public record Filter(String kind, String status, String confidence, String q, String target) {
    }

    private final JdbcClient jdbc;

    public ContentRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static Item map(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Item(rs.getLong("id"), rs.getString("kind"), rs.getString("subtype"), rs.getString("term"),
                rs.getString("translation"), rs.getString("example"), rs.getString("extra"), rs.getString("topic"),
                rs.getString("target"), rs.getInt("level"), rs.getString("status"), rs.getString("confidence"),
                rs.getString("source_ref"));
    }

    /** Chiave di deduplica: minuscole, senza accenti né punteggiatura, spazi compattati. */
    public static String dedupeKey(String term) {
        String n = Normalizer.normalize(term, Normalizer.Form.NFD).replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT).replace('’', '\'').replaceAll("[^a-z0-9' ]+", " ").replaceAll("\\s+", " ")
                .trim();
        return n.length() > 480 ? n.substring(0, 480) : n;
    }

    private static String cut(String s, int max) {
        return s == null ? null : (s.length() > max ? s.substring(0, max) : s);
    }

    /** Inserisce solo se (kind, dedupe_key) non esiste già. Restituisce true se ha inserito. */
    public boolean insertIfAbsent(ParsedItem p, String status) {
        String key = dedupeKey(p.term());
        if (key.isBlank()) {
            return false;
        }
        int n = jdbc.sql("""
                        INSERT INTO content_item (kind, subtype, term, translation, example, extra, topic, target, status,
                                                  confidence, source_ref, position, dedupe_key)
                        SELECT :kind, :sub, :term, :tr, :ex, :extra, :topic, :target, :status, :conf, :src, :pos, :key
                        WHERE NOT EXISTS (SELECT 1 FROM content_item WHERE kind = :kind AND dedupe_key = :key)""")
                .param("kind", p.kind()).param("sub", p.subtype()).param("term", cut(p.term(), 500))
                .param("tr", cut(p.translation(), 800)).param("ex", cut(p.example(), 800))
                .param("extra", cut(p.extra(), 300)).param("topic", cut(p.topic(), 80))
                .param("target", cut(p.target(), 60)).param("status", status)
                .param("conf", p.highConfidence() ? "HIGH" : "LOW").param("src", cut(p.sourceRef(), 200))
                .param("pos", p.position()).param("key", key).update();
        return n > 0;
    }

    /**
     * Come {@link #insertIfAbsent}, ma se l'elemento esiste già ne aggiorna il testo. Gli elementi rifiutati dall'utente
     * restano rifiutati; quelli marcati SUPERSEDED (vedi {@link #markCourseItemsSuperseded}) prendono lo stato indicato.
     */
    public boolean upsert(ParsedItem p, String status) {
        String key = dedupeKey(p.term());
        if (key.isBlank()) {
            return false;
        }
        int n = jdbc.sql("""
                        UPDATE content_item SET subtype = :sub, term = :term, translation = :tr, example = :ex,
                            extra = :extra, topic = :topic, target = :target, confidence = :conf, source_ref = :src,
                            position = :pos,
                            status = CASE WHEN status = 'SUPERSEDED' THEN :status ELSE status END
                        WHERE kind = :kind AND dedupe_key = :key""")
                .param("kind", p.kind()).param("sub", p.subtype()).param("term", cut(p.term(), 500))
                .param("tr", cut(p.translation(), 800)).param("ex", cut(p.example(), 800))
                .param("extra", cut(p.extra(), 300)).param("topic", cut(p.topic(), 80))
                .param("target", cut(p.target(), 60)).param("status", status)
                .param("conf", p.highConfidence() ? "HIGH" : "LOW").param("src", cut(p.sourceRef(), 200))
                .param("pos", p.position()).param("key", key).update();
        return n == 0 && insertIfAbsent(p, status);
    }

    /** Prima di una reimportazione con sostituzione: segna gli elementi del corso non rifiutati dall'utente. */
    public int markCourseItemsSuperseded() {
        return jdbc.sql("UPDATE content_item SET status = 'SUPERSEDED' WHERE source_ref IS NOT NULL AND status IN ('DRAFT','APPROVED')")
                .update();
    }

    /** Dopo la reimportazione: gli elementi non più prodotti diventano rifiutati (restano nel database, non si usano). */
    public int rejectSuperseded() {
        return jdbc.sql("UPDATE content_item SET status = 'REJECTED' WHERE status = 'SUPERSEDED'").update();
    }

    public Optional<Item> find(long id) {
        return jdbc.sql("SELECT * FROM content_item WHERE id = :id").param("id", id).query(ContentRepo::map).optional();
    }

    public List<Item> list(Filter f, int limit, int offset) {
        var where = new ArrayList<String>();
        var params = new java.util.HashMap<String, Object>();
        build(f, where, params);
        String sql = "SELECT * FROM content_item" + (where.isEmpty() ? "" : " WHERE " + String.join(" AND ", where))
                + " ORDER BY kind, id LIMIT :lim OFFSET :off";
        params.put("lim", limit);
        params.put("off", offset);
        return jdbc.sql(sql).params(params).query(ContentRepo::map).list();
    }

    public long count(Filter f) {
        var where = new ArrayList<String>();
        var params = new java.util.HashMap<String, Object>();
        build(f, where, params);
        String sql = "SELECT COUNT(*) FROM content_item" + (where.isEmpty() ? "" : " WHERE " + String.join(" AND ", where));
        return jdbc.sql(sql).params(params).query(Long.class).single();
    }

    private static void build(Filter f, List<String> where, Map<String, Object> params) {
        if (f.kind() != null && !f.kind().isBlank()) {
            where.add("kind = :kind");
            params.put("kind", f.kind());
        }
        if (f.status() != null && !f.status().isBlank()) {
            where.add("status = :status");
            params.put("status", f.status());
        }
        if (f.confidence() != null && !f.confidence().isBlank()) {
            where.add("confidence = :conf");
            params.put("conf", f.confidence());
        }
        if (f.target() != null && !f.target().isBlank()) {
            where.add("target = :target");
            params.put("target", f.target());
        }
        if (f.q() != null && !f.q().isBlank()) {
            where.add("(LOWER(term) LIKE :q OR LOWER(COALESCE(translation, '')) LIKE :q)");
            params.put("q", "%" + f.q().trim().toLowerCase(Locale.ROOT).replace("%", "") + "%");
        }
    }

    public void update(long id, String status, String term, String translation, String example) {
        jdbc.sql("""
                        UPDATE content_item SET status = COALESCE(:s, status), term = COALESCE(:t, term),
                               translation = COALESCE(:tr, translation), example = COALESCE(:ex, example) WHERE id = :id""")
                .param("s", status).param("t", term).param("tr", translation).param("ex", example).param("id", id)
                .update();
    }

    public int approveAllHigh(String kind) {
        return jdbc.sql("UPDATE content_item SET status = 'APPROVED' WHERE status = 'DRAFT' AND confidence = 'HIGH'"
                        + (kind == null || kind.isBlank() ? "" : " AND kind = :k"))
                .params(kind == null || kind.isBlank() ? Map.of() : Map.of("k", kind)).update();
    }

    public List<Map<String, Object>> stats() {
        return jdbc.sql("SELECT kind, status, confidence, COUNT(*) AS n FROM content_item GROUP BY kind, status, confidence "
                + "ORDER BY kind, status, confidence").query().listOfRows();
    }

    /** Strutture grammaticali con almeno una domanda approvata, e quante. */
    public List<Map<String, Object>> approvedTargets() {
        return jdbc.sql("SELECT target, COUNT(*) AS n FROM content_item WHERE kind = 'QUESTION' AND status = 'APPROVED' "
                + "AND target IS NOT NULL GROUP BY target ORDER BY target").query().listOfRows();
    }

    public long approvedQuestionCount() {
        return jdbc.sql("SELECT COUNT(*) FROM content_item WHERE kind = 'QUESTION' AND status = 'APPROVED'")
                .query(Long.class).single();
    }

    /** Domande approvate, per la coda di una lezione (filtro facoltativo sulla struttura grammaticale). */
    public List<Item> approvedQuestions(String target, int limit) {
        String sql = "SELECT * FROM content_item WHERE kind = 'QUESTION' AND status = 'APPROVED'"
                + (target == null || target.isBlank() ? "" : " AND target = :t") + " ORDER BY position, id LIMIT :lim";
        var q = jdbc.sql(sql).param("lim", limit);
        if (target != null && !target.isBlank()) {
            q = q.param("t", target);
        }
        return q.query(ContentRepo::map).list();
    }
}
