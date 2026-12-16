package io.github.auticad.teachenglish.ai;

import io.github.auticad.teachenglish.tutor.TutorDtos.Correction;
import io.github.auticad.teachenglish.tutor.TutorDtos.DebriefAi;
import io.github.auticad.teachenglish.tutor.TutorDtos.HintText;
import io.github.auticad.teachenglish.tutor.TutorDtos.NewWord;
import io.github.auticad.teachenglish.tutor.TutorDtos.Questions;
import io.github.auticad.teachenglish.tutor.TutorDtos.Translation;
import io.github.auticad.teachenglish.tutor.TutorDtos.TurnAnalysis;
import io.github.auticad.teachenglish.tutor.TutorDtos.TutorReply;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Modalità dimostrativa: risposte deterministiche, senza rete e senza costi. Riconosce solo pochi errori tipici,
 * serve a provare l'interfaccia, la voce e i test. Non valuta davvero l'inglese.
 */
public class FakeGateway implements LlmGateway {

    private record Rule(Pattern pattern, String category, String corrected, String explanationIt, String severity) {
    }

    private static final List<Rule> RULES = List.of(
            new Rule(Pattern.compile("\\bI am agree\\b", Pattern.CASE_INSENSITIVE), "GRAMMAR", "I agree",
                    "«Agree» è già un verbo: in inglese non si dice «I am agree».", "MAJOR"),
            new Rule(Pattern.compile("\\b(he|she|it) don't\\b", Pattern.CASE_INSENSITIVE), "GRAMMAR",
                    "doesn't", "Con he, she, it il presente negativo usa «doesn't», non «don't».", "MAJOR"),
            new Rule(Pattern.compile("\\bmore better\\b", Pattern.CASE_INSENSITIVE), "GRAMMAR", "better",
                    "«Better» è già un comparativo: non serve «more».", "MINOR"),
            new Rule(Pattern.compile("\\bI have (went|ate|saw|did)\\b", Pattern.CASE_INSENSITIVE), "TENSE",
                    "I went / I have gone", "Il present perfect vuole il participio passato (gone, eaten, seen, done); "
                    + "«went» è il passato semplice.", "MAJOR"),
            new Rule(Pattern.compile("\\bdepend(s)? of\\b", Pattern.CASE_INSENSITIVE), "PREPOSITION", "depend on",
                    "In inglese si dice «depend on», non «depend of».", "MINOR"),
            new Rule(Pattern.compile("\\byesterday\\b[^.?!]*\\bI (go|eat|see|have|make)\\b", Pattern.CASE_INSENSITIVE),
                    "TENSE", "past simple", "Con «yesterday» si usa il passato semplice (I went, I ate, I saw...).",
                    "MAJOR"));

    private static final List<String> REACTIONS = List.of("Thanks for sharing that.", "That sounds interesting.",
            "Good, thank you. I see.", "Nice answer, thank you.");

    private static final List<String> FREE_FOLLOWUPS = List.of("Can you tell me a bit more about that?",
            "How did you feel about it?", "What do you usually do in that situation?",
            "Why is that important to you?");

    private static final Pattern ANSWER = Pattern.compile("LEARNER ANSWER:\\s*\"\"\"(.*?)\"\"\"", Pattern.DOTALL);
    private static final Pattern MODE = Pattern.compile("mode=(\\w+)");
    private static final Pattern TURN_NO = Pattern.compile("turn=(\\d+)");
    private static final Pattern QUESTION = Pattern.compile("QUESTION:\\s*(.*)");
    private static final Pattern LEVEL = Pattern.compile("HINT_LEVEL:\\s*(\\d)");
    private static final Pattern INPUT = Pattern.compile("INPUT:\\s*\"\"\"(.*?)\"\"\"", Pattern.DOTALL);
    private static final Pattern TEXT = Pattern.compile("TEXT:\\s*\"\"\"(.*?)\"\"\"", Pattern.DOTALL);
    private static final Pattern COUNT = Pattern.compile("COUNT:\\s*(\\d+)");

    private static final Map<String, String> PHRASES = Map.of(
            "come stai", "How are you?", "mi piace", "I like it.", "non lo so", "I don't know.",
            "ho fame", "I'm hungry.", "grazie mille", "Thank you very much.");

    @Override
    @SuppressWarnings("unchecked")
    public <T> Result<T> call(String kind, String system, String user, Class<T> type) {
        Object v;
        if (type == TutorReply.class) {
            v = reply(user);
        } else if (type == TurnAnalysis.class) {
            v = analysis(user);
        } else if (type == HintText.class) {
            v = hint(user);
        } else if (type == Translation.class) {
            v = translation(user);
        } else if (type == DebriefAi.class) {
            v = new DebriefAi("(Modalità dimostrativa) Hai completato la lezione. Con una chiave del modello "
                    + "configurata qui troverai un riepilogo personalizzato dei tuoi punti di forza e di quelli da "
                    + "migliorare.", List.of("Hai risposto a voce a tutte le domande."),
                    List.of("Speak a little slower and finish each sentence (parla un po' più lentamente e concludi "
                            + "ogni frase).", "Use connectors like because and so (usa connettivi come because e so)."),
                    List.of());
        } else if (type == Questions.class) {
            v = questions(user);
        } else {
            throw new IllegalArgumentException("Tipo non supportato dalla modalità dimostrativa: " + type);
        }
        return new Result<>((T) v, 0, 0, true);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> Result<T> callWithImage(String kind, String system, String user, byte[] image, String mimeType,
                                       Class<T> type) {
        if (type != io.github.auticad.teachenglish.tutor.TutorDtos.ImageText.class) {
            throw new IllegalArgumentException("Tipo non supportato dalla modalità dimostrativa: " + type);
        }
        var v = new io.github.auticad.teachenglish.tutor.TutorDtos.ImageText(
                "This is a demo text. In demo mode no real model reads your picture, so the text is always the same. "
                        + "Replace it with the text of your page before you start the lesson, or add a model key.",
                "(Demo) Nessun modello ha letto davvero l'immagine: questo è un testo di esempio.");
        return new Result<>((T) v, 0, 0, true);
    }

    @Override
    public boolean simulated() {
        return true;
    }

    private static String group(Pattern p, String s, int g, String def) {
        Matcher m = p.matcher(s);
        return m.find() ? m.group(g).trim() : def;
    }

    private TutorReply reply(String user) {
        String answer = group(ANSWER, user, 1, "");
        int turn = Integer.parseInt(group(TURN_NO, user, 1, "1"));
        String mode = group(MODE, user, 1, "INTERVIEW");
        String reaction = REACTIONS.get(Math.floorMod(turn, REACTIONS.size()));
        String follow = "";
        if ("FREE".equals(mode)) {
            follow = FREE_FOLLOWUPS.get(Math.floorMod(turn, FREE_FOLLOWUPS.size()));
        } else if (answer.split("\\s+").length < 6) {
            follow = "Can you tell me a little more?";
        }
        return new TutorReply(reaction, follow);
    }

    private TurnAnalysis analysis(String user) {
        String answer = group(ANSWER, user, 1, "");
        var found = new ArrayList<Correction>();
        for (Rule r : RULES) {
            Matcher m = r.pattern().matcher(answer);
            if (m.find()) {
                found.add(new Correction(r.category(), m.group(), r.corrected(), r.explanationIt(), r.severity()));
            }
        }
        var words = new ArrayList<NewWord>();
        if (answer.toLowerCase(Locale.ROOT).contains("very good")) {
            words.add(new NewWord("excellent", "eccellente"));
        }
        String note = found.isEmpty() ? "(Demo) Risposta chiara: continua così e prova ad aggiungere un motivo con «because»."
                : "(Demo) Ricontrolla la correzione indicata: è l'errore più utile da sistemare.";
        boolean reading = user.contains("reading comprehension=yes");
        String check = null;
        String feedback = null;
        if (reading) {
            int w = answer.trim().isEmpty() ? 0 : answer.trim().split("\\s+").length;
            check = w >= 8 ? "CORRECT" : w >= 4 ? "PARTLY" : "WRONG";
            feedback = check.equals("CORRECT") ? "(Demo) Risposta completa: riprende bene il testo."
                    : "(Demo) Risposta troppo breve: riguarda il testo e aggiungi un dettaglio.";
        }
        return new TurnAnalysis(found, words, "PARTLY", Math.min(5, 1 + answer.split("\\s+").length / 12), note,
                check, feedback);
    }

    private HintText hint(String user) {
        int level = Integer.parseInt(group(LEVEL, user, 1, "2"));
        String q = group(QUESTION, user, 1, "the question");
        return level <= 2 ? new HintText("Try starting with: \"I usually ... because ...\"")
                : new HintText("For example: \"I think it depends. Usually I prefer the simple option, because it is easier.\"  (question: " + q + ")");
    }

    private Translation translation(String user) {
        String in = group(INPUT, user, 1, "");
        String key = in.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L} ]", "").trim();
        String en = PHRASES.get(key);
        if (en == null) {
            en = "(demo mode: an API key is needed to translate) " + in;
        }
        return new Translation(en, "Tip: ripeti la frase ad alta voce due volte, la seconda più velocemente.");
    }

    private Questions questions(String user) {
        int n = Integer.parseInt(group(COUNT, user, 1, "3"));
        String text = group(TEXT, user, 1, "");
        String[] sentences = text.split("(?<=[.!?])\\s+");
        var qs = new ArrayList<String>();
        for (int i = 0; i < n; i++) {
            String s = sentences.length == 0 ? "" : sentences[i % sentences.length].trim();
            String[] w = s.split("\\s+");
            String head = String.join(" ", java.util.Arrays.copyOf(w, Math.min(5, w.length))).replaceAll("[\"“”]", "");
            qs.add(head.isBlank() ? "(demo) Question " + (i + 1) + ": what is the main idea of the text?"
                    : "(demo) Question " + (i + 1) + ": what does the text say after the words: " + head + "?");
        }
        return new Questions(qs);
    }
}
