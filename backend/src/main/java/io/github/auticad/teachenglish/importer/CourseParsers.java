package io.github.auticad.teachenglish.importer;

import io.github.auticad.teachenglish.importer.Lang.L;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parser deterministici (nessuna chiamata a modelli) per i formati reali dei file del corso. Ogni funzione è pura:
 * riceve le righe e restituisce gli elementi; i motivi di scarto vengono contati in {@code discarded}.
 */
public final class CourseParsers {

    private CourseParsers() {
    }

    /** Testo generato da un'altra "persona" che contamina alcune risposte del corso: mai importare. */
    static final Pattern PERSONA = Pattern.compile(
            "\\b(AI|artificial intelligence|not a person|language model|my assistant|prompt|photoshoot|photo session|"
                    + "image|photograph|lighting|camera)\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern NUMBER_PREFIX = Pattern.compile("^\\s*\\d{1,3}\\s*[.\\-):]?\\s*");
    private static final Pattern QUESTION = Pattern.compile(
            "^\\s*(?:\\d{1,3}\\s*[.\\-):]?\\s*)?(?:domanda\\s*[:\\-]\\s*)?([A-Z][^?]{6,200}\\?)(.*)$");
    private static final Pattern DASH_TERM = Pattern.compile(
            "^(?:\\d{1,3}\\s*[.\\-)]\\s*)?([A-Za-z][A-Za-z' ]{1,40}?)\\s+[-–—]\\s+(\\S.*)$");
    private static final Pattern ARROW = Pattern.compile("\\s*(?:-->|->|→)\\s*");
    private static final Pattern HEADING_UPPER = Pattern.compile("^[A-ZÀ-Ü][A-ZÀ-Ü ]{2,30}$");

    public static void count(Map<String, Integer> m, String key) {
        m.merge(key, 1, Integer::sum);
    }

    private static final Pattern LABEL = Pattern.compile(
            "^(?:new\\s+)?(?:b1\\s+)?(?:example|esempio|question|domanda|sentence|frase)\\s*\\d*\\s*[:\\-]\\s*",
            Pattern.CASE_INSENSITIVE);

    static String clean(String raw) {
        String s = raw.replace('\uFEFF', ' ').replace("**", "").replace("__", "").trim();
        if (s.startsWith("- ") || s.startsWith("* ") || s.startsWith("\u2022 ")) {
            s = s.substring(2).trim();
        }
        return LABEL.matcher(s).replaceFirst("").trim();
    }

    static String stripNumber(String s) {
        return NUMBER_PREFIX.matcher(s).replaceFirst("").trim();
    }

    /** Struttura grammaticale dedotta dal nome del file; null se non riconoscibile. */
    public static String targetFromName(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.contains("past_simple_present_perfect")) return "past vs perfect";
        if (n.contains("condizional")) return "conditional";
        if (n.contains("futuro") || n.contains("future")) return "future";
        if (n.contains("present_perfect")) return "present perfect";
        if (n.contains("simple_past") || n.contains("past_simple")) return "past simple";
        if (n.contains("passivo")) return "passive";
        if (n.contains("gerundio")) return "gerund";
        if (n.contains("modali")) return "modals";
        if (n.contains("dialogo")) return "dialogue";
        return null;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Elenchi curati di domande (Solo_domande.txt, prompt-condizionale-domande.txt)
    // ---------------------------------------------------------------------------------------------------------------

    public static List<ParsedItem> curatedQuestions(String src, List<String> lines, Map<String, Integer> discarded) {
        var out = new ArrayList<ParsedItem>();
        String topic = null;
        String target = null;
        boolean started = false;
        int pos = 0;
        for (String raw : lines) {
            String s = clean(raw);
            if (s.isEmpty()) {
                continue;
            }
            if (HEADING_UPPER.matcher(s).matches()) {
                topic = capitalize(s.toLowerCase(Locale.ROOT));
                target = null;
                started = true;
                continue;
            }
            if (s.matches("(?i)^(zero|first|second|third)\\s+conditional.*")) {
                target = s.toLowerCase(Locale.ROOT).replaceAll("\\s*\\(.*$", "").trim();
                topic = "Conditionals";
                started = true;
                continue;
            }
            Matcher m = QUESTION.matcher(s);
            if (started && m.matches() && Lang.detect(m.group(1)) != L.IT) {
                out.add(new ParsedItem("QUESTION", null, m.group(1).trim(), null, null, null, topic, target, true, src,
                        pos++));
            }
        }
        return out;
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Tabelle di riferimento
    // ---------------------------------------------------------------------------------------------------------------

    private static final Pattern PHRASAL_ROW = Pattern.compile("^\\s*(\\d{1,3})\\s{2,}(\\S.*?)\\s{2,}(\\S.*)$");

    /** Tabella "200 phrasal verbs": numero, verbo, traduzione; le traduzioni lunghe possono andare a capo. */
    public static List<ParsedItem> phrasalTable(String src, List<String> lines, Map<String, Integer> discarded) {
        var out = new ArrayList<ParsedItem>();
        int pos = 0;
        for (String raw : lines) {
            Matcher m = PHRASAL_ROW.matcher(raw);
            if (m.matches()) {
                String term = m.group(2).trim().toLowerCase(Locale.ROOT);
                if (Lang.words(term) <= 5) {
                    out.add(new ParsedItem("VOCAB", "PHRASAL", term, m.group(3).trim(), null, null, null, null, true,
                            src, pos++));
                    continue;
                }
            }
            if (!raw.isBlank() && !out.isEmpty() && raw.startsWith("   ") && !raw.trim().matches("\\d+.*")
                    && Lang.detect(raw) == L.IT) {
                // riga di continuazione della traduzione precedente
                var last = out.remove(out.size() - 1);
                out.add(new ParsedItem(last.kind(), last.subtype(), last.term(),
                        last.translation() + " " + raw.trim(), null, null, null, null, true, src, last.position()));
            }
        }
        return out;
    }

    private static final Pattern TENSE_ROW = Pattern.compile(
            "^\\s*to\\s+(\\S+(?:\\s\\S+)?)\\s{2,}(\\S+(?:/\\S+)?)\\s{2,}(\\S+(?:/\\S+)?)\\s{2,}(\\S.*)$");

    /** Tabella dei verbi con i tre tempi: base, past simple, past participle, traduzione. */
    public static List<ParsedItem> tenseTable(String src, List<String> lines, Map<String, Integer> discarded) {
        var out = new ArrayList<ParsedItem>();
        int pos = 0;
        for (String raw : lines) {
            Matcher m = TENSE_ROW.matcher(raw);
            if (m.matches()) {
                String base = m.group(1).trim();
                String past = m.group(2).trim();
                String pp = m.group(3).trim();
                String subtype = base.equalsIgnoreCase(stripEd(past)) && past.equals(pp) ? "REGULAR" : "IRREGULAR";
                out.add(new ParsedItem("VERB", subtype, base, m.group(4).trim(), null, past + "|" + pp, null, null,
                        true, src, pos++));
            }
        }
        return out;
    }

    private static String stripEd(String past) {
        if (past.endsWith("ied")) return past.substring(0, past.length() - 3) + "y";
        if (past.endsWith("ed")) return past.substring(0, past.length() - 2);
        return past;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // File generici del corso: domande, vocaboli, coppie di frasi
    // ---------------------------------------------------------------------------------------------------------------

    public static List<ParsedItem> generic(String src, String fileName, List<String> lines,
                                           Map<String, Integer> discarded) {
        var out = new ArrayList<ParsedItem>();
        String target = targetFromName(fileName);
        boolean phrasalFile = fileName.toLowerCase(Locale.ROOT).matches(".*(frasal|phrasal).*");
        boolean passive = "passive".equals(target);
        String pendingEn = null;
        boolean pendingIsAnswer = false;
        boolean answerNext = false;
        int pos = 0;

        for (int i = 0; i < lines.size(); i++) {
            String s = clean(lines.get(i));
            if (s.isEmpty() || s.matches("^[-*_=]{3,}$")) {
                pendingEn = null;
                pendingIsAnswer = false;
                continue;
            }

            // 1. coppie con freccia: "lhs --> rhs", "- English → Italiano"
            Matcher arrow = ARROW.matcher(s);
            if (arrow.find()) {
                String lhs = stripNumber(s.substring(0, arrow.start())).trim();
                String rhs = s.substring(arrow.end()).trim();
                if (lhs.isEmpty() && !rhs.isEmpty() && pendingEn != null && Lang.detect(rhs) == L.IT) {
                    if (pendingIsAnswer) {
                        count(discarded, "risposte a domande (testo personale o generato)");
                    } else {
                        addSentence(out, discarded, src, pendingEn, rhs, target, pos++);
                    }
                    pendingEn = null;
                    pendingIsAnswer = false;
                } else if (!lhs.isEmpty() && !rhs.isEmpty()) {
                    addPair(out, discarded, src, lhs, rhs, target, pos++);
                    pendingEn = null;
                    pendingIsAnswer = false;
                    answerNext = false;
                } else {
                    count(discarded, "righe di spiegazione con freccia");
                }
                continue;
            }

            // 2. domande in inglese
            Matcher q = QUESTION.matcher(s);
            if (q.matches() && Lang.detect(q.group(1)) != L.IT) {
                String text = LABEL.matcher(q.group(1).trim()).replaceFirst("").trim();
                if (PERSONA.matcher(text).find()) {
                    count(discarded, "domanda con testo estraneo (persona dell'IA)");
                } else {
                    boolean clean = q.group(2).isBlank();
                    boolean plausible = Lang.words(text) >= 3 && Lang.words(text) <= 22
                            && Lang.detect(text) == L.EN;
                    out.add(new ParsedItem("QUESTION", null, text, null, null, null, null, target,
                            clean && plausible, src, pos++));
                }
                pendingEn = null;
                pendingIsAnswer = false;
                answerNext = true;
                continue;
            }

            // 3. "termine - traduzione" (verbi frasali e simili) con esempio sulla riga seguente
            Matcher d = DASH_TERM.matcher(s);
            if (d.matches() && (phrasalFile || Lang.detect(d.group(2)) == L.IT)
                    && Lang.detect(d.group(2)) != L.EN) {
                String term = d.group(1).trim().toLowerCase(Locale.ROOT);
                String tr = d.group(2).trim();
                String example = null;
                int j = i + 1;
                while (j < lines.size() && clean(lines.get(j)).isEmpty()) {
                    j++;
                }
                if (j < lines.size() && j - i <= 2) {
                    String nxt = clean(lines.get(j));
                    if (!DASH_TERM.matcher(nxt).matches() && Lang.detect(nxt) == L.EN && Lang.words(nxt) >= 3
                            && !PERSONA.matcher(nxt).find()) {
                        example = stripNumber(nxt).replaceFirst("^[→>\\s]+", "");
                        i = j;
                    }
                }
                boolean high = Lang.words(term) <= 4 && Lang.detect(tr) != L.EN;
                out.add(new ParsedItem("VOCAB", Lang.words(term) > 1 ? "PHRASAL" : "WORD", term, tr, example, null,
                        null, target, high, src, pos++));
                pendingEn = null;
                continue;
            }

            // 4. frase inglese seguita (riga dopo) dalla traduzione italiana
            String body = LABEL.matcher(stripNumber(s)).replaceFirst("").trim();
            boolean parenthesised = body.startsWith("(") && body.endsWith(")");
            if (parenthesised) {
                body = body.substring(1, body.length() - 1).trim();
            }
            String lower = body.toLowerCase(Locale.ROOT);
            if (lower.startsWith("traduzione") || lower.startsWith("risposta") || lower.startsWith("translation")) {
                // blocchi domanda/risposta/traduzione: sono risposte personali o generate, non si importano
                count(discarded, "risposte e relative traduzioni (testo personale o generato)");
                pendingEn = null;
                pendingIsAnswer = false;
                continue;
            }
            L lang = Lang.detect(body);
            if (lang == L.IT && pendingEn != null) {
                if (pendingIsAnswer) {
                    count(discarded, "risposte a domande (testo personale o generato)");
                } else {
                    addSentence(out, discarded, src, pendingEn, body, target, pos++);
                }
                pendingEn = null;
                pendingIsAnswer = false;
            } else if (lang == L.EN && Lang.words(body) >= 4) {
                if (passive && pendingEn != null) {
                    out.add(new ParsedItem("SENTENCE", null, pendingEn, null, body, "passive", null, target, true, src,
                            pos++));
                    pendingEn = null;
                    pendingIsAnswer = false;
                } else {
                    pendingEn = body;
                    pendingIsAnswer = answerNext;
                }
                answerNext = false;
            } else {
                pendingEn = null;
                pendingIsAnswer = false;
            }
        }
        return out;
    }

    /** Punteggio di "italianità" di una parola o breve locuzione, dalle desinenze: serve solo a orientare le coppie. */
    static int italianScore(String t) {
        String w = t.trim().toLowerCase(Locale.ROOT);
        int score = 0;
        if (w.matches(".*[àèìòù].*")) score += 2;
        if (w.matches(".*(zione|mente|are|ere|ire|ità|oso|osa)$")) score += 2;
        if (w.matches(".*[aoi]$")) score += 1;
        if (w.matches(".*(tion|ing|ly|ed|ness|ous|ful)$")) score -= 2;
        if (w.matches(".*[kwyjxh].*")) score -= 1;
        return score;
    }

    private static void addSentence(List<ParsedItem> out, Map<String, Integer> discarded, String src, String en,
                                    String it, String target, int pos) {
        if (PERSONA.matcher(en).find()) {
            count(discarded, "frase con testo estraneo (persona dell'IA)");
            return;
        }
        int w = Lang.words(en);
        boolean high = w >= 4 && w <= 28 && Lang.detect(en) == L.EN && Lang.detect(it) == L.IT;
        out.add(new ParsedItem("SENTENCE", null, en.trim(), it.trim(), null, null, null, target, high, src, pos));
    }

    private static void addPair(List<ParsedItem> out, Map<String, Integer> discarded, String src, String lhs,
                                String rhs, String target, int pos) {
        L a = Lang.detect(lhs);
        L b = Lang.detect(rhs);
        String en;
        String it;
        boolean sure;
        if (a == L.EN && b != L.EN) {
            en = lhs; it = rhs; sure = b == L.IT;
        } else if (b == L.EN && a != L.EN) {
            en = rhs; it = lhs; sure = a == L.IT;
        } else if (a == L.IT && b == L.UNKNOWN) {
            en = rhs; it = lhs; sure = false;
        } else if (a == b && a != L.UNKNOWN) {
            count(discarded, "coppie con le due colonne nella stessa lingua");
            return;
        } else if (italianScore(lhs) > italianScore(rhs)) {
            en = rhs; it = lhs; sure = false;   // parole sole: la desinenza fa pensare che la prima sia italiana
        } else {
            en = lhs; it = rhs; sure = false;   // nel dubbio inglese → italiano; resta LOW, da rivedere
        }
        en = en.replaceAll("^[\"“]|[\"”]$", "").trim();
        it = it.trim();
        if (en.isEmpty() || it.isEmpty() || PERSONA.matcher(en).find()) {
            count(discarded, "coppie vuote o con testo estraneo");
            return;
        }
        int w = Lang.words(en);
        boolean fullSentence = w >= 6 || (w >= 4 && en.matches(".*[.!?]$"));
        if (fullSentence) {
            out.add(new ParsedItem("SENTENCE", null, en, it, null, null, null, target, sure && w <= 28, src, pos));
        } else {
            out.add(new ParsedItem("VOCAB", w == 1 ? "WORD" : "PHRASE", en.toLowerCase(Locale.ROOT), it, null, null,
                    null, target, sure, src, pos));
        }
    }
}
