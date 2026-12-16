package io.github.auticad.teachenglish.importer;

import io.github.auticad.teachenglish.content.ContentRepo;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Legge i file del corso incorporati nell'app (classpath:corso-gol/**) e li trasforma in elementi di studio.
 * L'operazione si può ripetere: gli elementi già presenti vengono riconosciuti e non duplicati.
 */
@Service
public class CourseImporter {

    public record Report(int filesRead, List<String> filesSkipped, int found, int inserted, int duplicates,
                         Map<String, Integer> discarded, Map<String, Integer> insertedByKind,
                         Map<String, Integer> insertedByStatus, Map<String, Integer> insertedBySource) {
    }

    private enum Type { CURATED_QUESTIONS, TABLE_PHRASAL, TABLE_TENSES, SKIP, GENERIC }

    private record Plan(Type type, String reason) {
    }

    private ContentCleaner lastCleaner;

    /** Righe della tabella di revisione che nell'ultima importazione non hanno trovato nessun elemento (per i test). */
    public List<String> unusedReviewRules() {
        return lastCleaner == null ? List.of() : lastCleaner.unusedRules();
    }

    private final ContentRepo repo;
    private final JdbcClient jdbc;
    private final JsonMapper json;

    public CourseImporter(ContentRepo repo, JdbcClient jdbc, JsonMapper json) {
        this.repo = repo;
        this.jdbc = jdbc;
        this.json = json;
    }

    static Plan classify(String rel) {
        String n = rel.toLowerCase(Locale.ROOT);
        String base = n.substring(n.lastIndexOf('/') + 1);
        if (base.equals("solo_domande.txt") || base.equals("prompt-condizionale-domande.txt")) {
            return new Plan(Type.CURATED_QUESTIONS, null);
        }
        if (n.equals("riferimenti/200-phrasal-verbs.txt")) return new Plan(Type.TABLE_PHRASAL, null);
        if (n.equals("riferimenti/verbi-tre-tempi.txt")) return new Plan(Type.TABLE_TENSES, null);
        if (base.startsWith("domande-risp")) {
            return new Plan(Type.SKIP, "risposte personali dell'utente: non si incorporano");
        }
        if (base.startsWith("esercizio") || base.startsWith("esrcizio")) {
            return new Plan(Type.SKIP, "esercizi scritti dall'utente, con errori: non si incorporano");
        }
        if (base.startsWith("riepilogo")) {
            return new Plan(Type.SKIP, "riepiloghi con risposte generate (anche di un'altra persona dell'IA)");
        }
        if (base.startsWith("possibili_risposte") || base.startsWith("collocation") || base.startsWith("connotation")) {
            return new Plan(Type.SKIP, "elenchi di espressioni senza traduzione");
        }
        if (base.startsWith("appunti")) return new Plan(Type.SKIP, "appunti liberi");
        return new Plan(Type.GENERIC, null);
    }

    private record Source(String rel, List<String> lines) {
    }

    private List<Source> readAll() throws IOException {
        Resource[] all = new PathMatchingResourcePatternResolver().getResources("classpath*:corso-gol/**/*.txt");
        var out = new ArrayList<Source>();
        for (Resource r : all) {
            String url = URLDecoder.decode(r.getURL().toString().replace("+", "%2B"), StandardCharsets.UTF_8);
            int i = url.indexOf("/corso-gol/");
            if (i < 0) {
                continue;
            }
            String rel = url.substring(i + "/corso-gol/".length());
            String text = new String(r.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            out.add(new Source(rel, Arrays.asList(text.split("\\R", -1))));
        }
        // prima le fonti curate: se una domanda compare anche nei file giornalieri, vince la versione già approvata
        out.sort(Comparator.comparing((Source x) -> classify(x.rel()).type() == Type.GENERIC)
                .thenComparing(Source::rel));
        return out;
    }

    /** Importazione che aggiunge solo gli elementi nuovi. */
    @Transactional
    public Report run(long userId) throws IOException {
        return run(userId, false);
    }

    /**
     * @param replace {@code true}: aggiorna anche gli elementi già presenti con il testo corretto e rifiuta quelli del
     *                corso che non esistono più (utile se si erano già importati i dati prima della revisione);
     *                sovrascrive le modifiche manuali fatte a quegli elementi. Gli elementi rifiutati dall'utente restano rifiutati.
     */
    @Transactional
    public Report run(long userId, boolean replace) throws IOException {
        var cleaner = ContentCleaner.load();
        lastCleaner = cleaner;
        if (replace) {
            repo.markCourseItemsSuperseded();
        }
        var discarded = new TreeMap<String, Integer>();
        var skipped = new ArrayList<String>();
        var byKind = new TreeMap<String, Integer>();
        var byStatus = new TreeMap<String, Integer>();
        var bySource = new TreeMap<String, Integer>();
        int read = 0;
        int found = 0;
        int inserted = 0;
        int dup = 0;

        var seenKeys = new java.util.HashSet<String>();
        for (Source s : readAll()) {
            Plan plan = classify(s.rel());
            if (plan.type() == Type.SKIP) {
                skipped.add(s.rel() + " — " + plan.reason());
                continue;
            }
            read++;
            String name = s.rel().substring(s.rel().lastIndexOf('/') + 1);
            List<ParsedItem> items = switch (plan.type()) {
                case CURATED_QUESTIONS -> CourseParsers.curatedQuestions(s.rel(), s.lines(), discarded);
                case TABLE_PHRASAL -> CourseParsers.phrasalTable(s.rel(), s.lines(), discarded);
                case TABLE_TENSES -> CourseParsers.tenseTable(s.rel(), s.lines(), discarded);
                default -> CourseParsers.generic(s.rel(), name, s.lines(), discarded);
            };
            boolean curated = plan.type() != Type.GENERIC;
            for (ParsedItem raw : items) {
                ParsedItem p = cleaner.clean(raw, discarded);
                if (p == null) {
                    continue;
                }
                found++;
                // a parità di chiave vince la prima fonte (quelle curate vengono lette per prime), anche in sostituzione
                if (!seenKeys.add(p.kind() + "\t" + ContentRepo.dedupeKey(p.term()))) {
                    dup++;
                    continue;
                }
                // Tutto il materiale incorporato è stato riletto a mano (vedi ContentCleaner): ciò che resta è approvato.
                String status = "APPROVED";
                if (replace ? repo.upsert(p, status) : repo.insertIfAbsent(p, status)) {
                    inserted++;
                    CourseParsers.count(byKind, p.kind());
                    CourseParsers.count(byStatus, status + (p.highConfidence() ? "/HIGH" : "/LOW"));
                    CourseParsers.count(bySource, curated ? s.rel() : "(file giornalieri)");
                } else {
                    dup++;
                }
            }
        }
        for (ParsedItem p : cleaner.additions()) {
            found++;
            if (!seenKeys.add(p.kind() + "\t" + ContentRepo.dedupeKey(p.term()))) {
                dup++;
                continue;
            }
            if (replace ? repo.upsert(p, "APPROVED") : repo.insertIfAbsent(p, "APPROVED")) {
                inserted++;
                CourseParsers.count(byKind, p.kind());
                CourseParsers.count(byStatus, "APPROVED/HIGH");
                CourseParsers.count(bySource, ContentCleaner.REVIEW_SOURCE);
            } else {
                dup++;
            }
        }
        if (replace) {
            int rejected = repo.rejectSuperseded();
            if (rejected > 0) {
                discarded.put("elementi di una importazione precedente non più presenti (rifiutati)", rejected);
            }
        }
        var report = new Report(read, skipped, found, inserted, dup, discarded, byKind, byStatus, bySource);
        jdbc.sql("INSERT INTO import_run (user_id, report_json) VALUES (:u, :r)").param("u", userId)
                .param("r", json.writeValueAsString(report)).update();
        return report;
    }

    public String lastReportJson() {
        return jdbc.sql("SELECT report_json FROM import_run ORDER BY id DESC LIMIT 1").query(String.class).optional()
                .orElse(null);
    }
}
