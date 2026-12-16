package io.github.auticad.teachenglish.importer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pulisce gli elementi letti dai file del corso prima del salvataggio.
 * <p>
 * Due livelli: (1) regole generali che tolgono i residui di formattazione (frecce, asterischi, simboli, trattini
 * attorno ai connettivi, note incollate) e (2) una tabella di revisione manuale ({@code importer/revisione.tsv}) con
 * le correzioni puntuali: refusi, traduzioni sbagliate, elementi incomprensibili da scartare, elementi da aggiungere.
 * Ogni riga della tabella deve trovare almeno un elemento: lo verifica un test, così la tabella non invecchia in silenzio.
 */
public final class ContentCleaner {

    public static final String REVIEW_SOURCE = "revisione-manuale";

    private record Rule(String action, String kind, String term, String newTerm, String newTranslation, String newExample) {
    }

    private final Map<String, Rule> rules = new HashMap<>();
    private final List<Rule> additions = new ArrayList<>();
    private final Set<String> used = new HashSet<>();

    private ContentCleaner() {
    }

    public static ContentCleaner load() {
        var c = new ContentCleaner();
        try (var in = ContentCleaner.class.getResourceAsStream("/importer/revisione.tsv")) {
            if (in == null) {
                throw new IllegalStateException("manca importer/revisione.tsv");
            }
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] f = line.split("\t", -1);
                if (f.length < 6) {
                    throw new IllegalStateException("riga di revisione malformata: " + line);
                }
                var r = new Rule(f[0], f[1], f[2], f[3], f[4], f[5]);
                if (r.action().equals("ADD")) {
                    c.additions.add(r);
                } else {
                    c.rules.put(ruleKey(r.kind(), r.term()), r);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return c;
    }

    private static String ruleKey(String kind, String term) {
        return kind + "\t" + term.replaceAll("\\s+", " ").trim();
    }

    /** Righe della tabella (DROP/FIX) che non hanno trovato nessun elemento nell'ultima importazione. */
    public List<String> unusedRules() {
        var out = new ArrayList<String>();
        for (var e : rules.entrySet()) {
            if (!used.contains(e.getKey())) {
                out.add(e.getValue().action() + " " + e.getValue().kind() + " " + e.getValue().term());
            }
        }
        return out;
    }

    /** Elementi aggiunti dalla revisione (vocaboli o frasi che erano incollati dentro altre righe). */
    public List<ParsedItem> additions() {
        var out = new ArrayList<ParsedItem>();
        int pos = 0;
        for (Rule r : additions) {
            out.add(new ParsedItem(r.kind(), r.kind().equals("VOCAB") ? "WORD" : null, tidy(r.term(), r.kind(), false),
                    blankToNull(tidy(r.newTranslation(), r.kind(), true)), blankToNull(r.newExample().equals("=") ? "" : r.newExample()),
                    null, null, null, true, REVIEW_SOURCE, pos++));
        }
        return out;
    }

    /** Applica la pulizia; {@code null} se l'elemento va scartato. */
    public ParsedItem clean(ParsedItem p, Map<String, Integer> discarded) {
        String term = p.term();
        String tr = p.translation();
        String ex = p.example();
        String key = ruleKey(p.kind(), term);
        Rule r = rules.get(key);
        if (r != null) {
            used.add(key);
            if (r.action().equals("DROP")) {
                CourseParsers.count(discarded, "scartato dalla revisione manuale (incomprensibile o fuori contesto)");
                return null;
            }
            if (!r.newTerm().equals("=")) {
                term = r.newTerm();
            }
            if (!r.newTranslation().equals("=")) {
                tr = r.newTranslation();
            }
            if (!r.newExample().equals("=")) {
                ex = r.newExample();
            }
        }
        term = tidy(term, p.kind(), false);
        tr = blankToNull(tidy(tr, p.kind(), true));
        ex = blankToNull(tidy(ex, p.kind(), false));
        if (term.isBlank()) {
            CourseParsers.count(discarded, "testo vuoto dopo la pulizia");
            return null;
        }
        return new ParsedItem(p.kind(), p.subtype(), term, tr, ex, p.extra(), p.topic(), p.target(), p.highConfidence(),
                p.sourceRef(), p.position());
    }

    // ---- regole generali -------------------------------------------------------------------------------------

    private static final Pattern LEADING_SYMBOLS = Pattern.compile("^[\\p{So}\\p{Sk}\\p{Cs}\\s>*•-]+(?=[\\p{L}\"“'‘(\\d])");
    private static final Pattern LABEL_BEFORE_SENTENCE = Pattern.compile("^[^*]{1,30}\\s[–-]\\s\\*(.+)\\*\\s*$");
    private static final Pattern OPPURE = Pattern.compile("^\\*oppure\\*\\s*\\*(.+)\\*\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern WRAPPED = Pattern.compile("^\\*(.+)\\*$");
    private static final Pattern DASHED_CONNECTIVE = Pattern.compile("(^|\\s)-([A-Za-z][A-Za-z ]*[A-Za-z])-(?=\\s|$)");
    private static final Pattern LABEL_PREFIX = Pattern.compile("^(Italiano|Italian|Traduzione)\\s*:\\s*", Pattern.CASE_INSENSITIVE);
    private static final Pattern ELLIPSIS = Pattern.compile("\\.{3,}\\s*$");

    static String tidy(String s, String kind, boolean translation) {
        if (s == null) {
            return null;
        }
        String t = s.replace(' ', ' ').trim();
        Matcher m = OPPURE.matcher(t);
        if (m.matches()) {
            t = m.group(1);
        }
        m = LABEL_BEFORE_SENTENCE.matcher(t);
        if (m.matches()) {
            t = m.group(1);
        }
        m = WRAPPED.matcher(t);
        if (m.matches()) {
            t = m.group(1);
        }
        t = LABEL_PREFIX.matcher(t).replaceFirst("");
        t = DASHED_CONNECTIVE.matcher(t).replaceAll("$1$2");
        t = LEADING_SYMBOLS.matcher(t).replaceFirst("");
        t = ELLIPSIS.matcher(t).replaceFirst(".");
        t = t.replaceAll("\\s+", " ").replaceAll("\\s+([,;:.!?])", "$1").trim();
        t = t.replaceAll("[,;]+$", "").trim();
        t = t.replace("perchè", "perché").replace("Perchè", "Perché").replace("benchè", "benché");
        t = t.replaceAll("\\bpò\\b", "po'");
        if (!translation) {
            t = t.replaceAll("^i ", "I ").replaceAll("\\bi(['’])(m|ll|ve|d)\\b", "I$1$2").replaceAll(" i ", " I ");
        }
        if (t.isEmpty()) {
            return t;
        }
        boolean sentenceLike = kind.equals("QUESTION") || kind.equals("SENTENCE");
        if (sentenceLike) {
            t = upperFirst(t);
            if (!t.matches(".*[.!?…»\"”)]$")) {
                t = t + (kind.equals("QUESTION") ? "?" : ".");
            }
        }
        return t;
    }

    private static String upperFirst(String t) {
        int cp = t.codePointAt(0);
        if (!Character.isLetter(cp)) {
            return t;
        }
        return new String(Character.toChars(Character.toUpperCase(cp))) + t.substring(Character.charCount(cp));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    static String normalizedForTest(String s) {
        return s.toLowerCase(Locale.ROOT);
    }
}
