package io.github.auticad.teachenglish.tutor;

import io.github.auticad.teachenglish.ai.LlmGateway;
import io.github.auticad.teachenglish.ai.Prompts;
import io.github.auticad.teachenglish.common.ApiException;
import io.github.auticad.teachenglish.config.AppProperties;
import io.github.auticad.teachenglish.content.ContentRepo;
import io.github.auticad.teachenglish.profile.ProfileController;
import io.github.auticad.teachenglish.tutor.TutorDtos.AnswerRequest;
import io.github.auticad.teachenglish.tutor.TutorDtos.AnswerResponse;
import io.github.auticad.teachenglish.tutor.TutorDtos.Debrief;
import io.github.auticad.teachenglish.tutor.TutorDtos.HintText;
import io.github.auticad.teachenglish.tutor.TutorDtos.SessionDetail;
import io.github.auticad.teachenglish.tutor.TutorDtos.SessionView;
import io.github.auticad.teachenglish.tutor.TutorDtos.StartRequest;
import io.github.auticad.teachenglish.tutor.TutorDtos.StartResponse;
import io.github.auticad.teachenglish.tutor.TutorDtos.Translation;
import io.github.auticad.teachenglish.tutor.TutorDtos.TurnAnalysis;
import io.github.auticad.teachenglish.tutor.TutorDtos.TurnView;
import io.github.auticad.teachenglish.tutor.TutorDtos.TutorReply;
import io.github.auticad.teachenglish.usage.UsageService;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/** Logica della lezione: avvio, scambio di battute, suggerimenti, traduzione, chiusura. */
@Service
public class TutorService {

    private static final int MAX_ANSWER_CHARS = 1500;
    /** Testo della lezione di lettura: abbastanza lungo da avere domande sensate, abbastanza corto da costare poco. */
    public static final int MIN_SOURCE_CHARS = 80;
    public static final int MAX_SOURCE_CHARS = 8000;
    private static final String[] LEVELS = {"A2", "B1", "B1+", "B2", "B2+"};

    private final TutorRepo repo;
    private final ContentRepo content;
    private final LlmGateway llm;
    private final UsageService usage;
    private final AnalysisService analysis;
    private final DebriefService debriefService;
    private final ProfileController profiles;
    private final JsonMapper json;
    private final AppProperties props;

    public TutorService(TutorRepo repo, ContentRepo content, LlmGateway llm, UsageService usage,
                        AnalysisService analysis, DebriefService debriefService, ProfileController profiles,
                        JsonMapper json, AppProperties props) {
        this.repo = repo;
        this.content = content;
        this.llm = llm;
        this.usage = usage;
        this.analysis = analysis;
        this.debriefService = debriefService;
        this.profiles = profiles;
        this.json = json;
        this.props = props;
    }

    public static String levelLabel(int level) {
        return LEVELS[Math.max(1, Math.min(5, level)) - 1];
    }

    /** Il testo dell'utente è un dato: niente virgolette triple che chiuderebbero il blocco, lunghezza limitata. */
    public static String sanitize(String s) {
        String t = s == null ? "" : s.replace("\"\"\"", "'''").strip();
        return t.length() > MAX_ANSWER_CHARS ? t.substring(0, MAX_ANSWER_CHARS) : t;
    }

    /** Il testo da leggere è un dato: niente virgolette triple, a capo normalizzati, paragrafi conservati. */
    public static String sanitizeSource(String s) {
        return s == null ? "" : s.replace("\"\"\"", "'''").replace("\r\n", "\n").replace('\r', '\n').strip();
    }

    private List<String> questions(TutorRepo.SessionRow s) {
        if (s.questionsJson() == null || s.questionsJson().isBlank()) {
            return List.of();
        }
        return Arrays.asList(json.readValue(s.questionsJson(), String[].class));
    }

    /** Domande preparate dal modello: senza numerazione, senza doppioni, non vuote, al massimo quante richieste. */
    public static List<String> cleanQuestions(List<String> raw, int max) {
        var out = new ArrayList<String>();
        var seen = new java.util.HashSet<String>();
        for (String q : raw == null ? List.<String>of() : raw) {
            if (q == null) {
                continue;
            }
            String t = q.replaceAll("\\s+", " ").replaceFirst("^\\s*(\\d+\\s*[.)]|[-•*])\\s*", "").strip();
            if (t.length() > 300) {
                t = t.substring(0, 300).strip();
            }
            if (t.length() >= 8 && seen.add(t.toLowerCase(java.util.Locale.ROOT)) && out.size() < max) {
                out.add(t);
            }
        }
        return out;
    }

    private static String readingTitle(String topic, String source) {
        if (topic != null) {
            return topic;
        }
        String[] words = source.replaceAll("\\s+", " ").split(" ");
        String head = String.join(" ", Arrays.copyOf(words, Math.min(6, words.length)));
        return "Testo: " + (head.length() > 60 ? head.substring(0, 60).strip() : head);
    }

    private TutorRepo.SessionRow owned(long userId, long sessionId) {
        return repo.findSession(sessionId, userId).orElseThrow(() -> ApiException.notFound("Lezione"));
    }

    private List<Long> queue(TutorRepo.SessionRow s) {
        if ("READING".equals(s.mode())) {
            return java.util.stream.LongStream.range(0, questions(s).size()).boxed().toList();
        }
        if (s.queueIds() == null || s.queueIds().isBlank()) {
            return List.of();
        }
        return Arrays.stream(s.queueIds().split(",")).map(Long::parseLong).toList();
    }

    // ---------------------------------------------------------------------------------------------------------------

    public StartResponse start(long userId, StartRequest req) {
        String mode = req.mode() == null ? "INTERVIEW" : req.mode().toUpperCase();
        if (!mode.equals("INTERVIEW") && !mode.equals("FREE") && !mode.equals("READING")) {
            throw ApiException.badRequest("Modalità non valida.");
        }
        int level = profiles.load(userId).level();
        String target = blankToNull(req.target());
        String topic = blankToNull(req.topic());
        String queueIds = null;
        String opening;
        Long firstQuestionId = null;
        String readingSource = null;
        String readingQuestions = null;

        if (mode.equals("INTERVIEW")) {
            int count = req.count() == null ? 10 : Math.max(1, Math.min(30, req.count()));
            var pool = new ArrayList<>(content.approvedQuestions(target, 1000));
            if (pool.isEmpty()) {
                throw ApiException.badRequest("Non ci sono domande approvate"
                        + (target == null ? "" : " per «" + target + "»")
                        + ". Importa e approva il materiale dalla pagina Contenuti.");
            }
            Collections.shuffle(pool);
            var picked = pool.subList(0, Math.min(count, pool.size()));
            queueIds = picked.stream().map(q -> Long.toString(q.id())).collect(Collectors.joining(","));
            firstQuestionId = picked.get(0).id();
            opening = "Hello! Let's practise English together. I have " + picked.size()
                    + " questions for you. Take your time. Here is the first one: " + picked.get(0).term();
        } else if (mode.equals("READING")) {
            String raw = req.text() == null ? "" : req.text().strip();
            if (raw.length() > MAX_SOURCE_CHARS) {
                throw ApiException.badRequest("Il testo è troppo lungo (massimo " + MAX_SOURCE_CHARS
                        + " caratteri): usa un brano più breve.");
            }
            readingSource = sanitizeSource(raw);
            if (readingSource.length() < MIN_SOURCE_CHARS) {
                throw ApiException.badRequest("Il testo è troppo corto: servono almeno " + MIN_SOURCE_CHARS
                        + " caratteri per preparare delle domande.");
            }
            int count = req.count() == null ? 5 : Math.max(1, Math.min(10, req.count()));
            usage.assertAllowed();
            var res = llm.call("comprehension", Prompts.get("comprehension"),
                    "COUNT: " + count + "\nTEXT: \"\"\"" + readingSource + "\"\"\"", TutorDtos.Questions.class);
            usage.record(userId, "comprehension", res.tokensIn(), res.tokensOut(), res.simulated());
            var qs = cleanQuestions(res.value() == null ? null : res.value().questions(), count);
            if (qs.isEmpty()) {
                throw new ApiException(org.springframework.http.HttpStatus.BAD_GATEWAY,
                        "Non sono riuscito a preparare le domande per questo testo. Riprova, oppure usa un brano più lungo.");
            }
            readingQuestions = json.writeValueAsString(qs);
            topic = readingTitle(topic, readingSource);
            opening = "Hello! Let's talk about the text you chose. I have " + qs.size()
                    + " questions about it. Take your time. Here is the first one: " + qs.get(0);
        } else {
            opening = "Hello! Let's have a relaxed chat" + (topic == null ? "" : " about " + topic) + ". "
                    + (topic == null ? "What is on your mind today?" : "What do you like most about " + topic + "?");
        }

        long id = mode.equals("READING")
                ? repo.createReadingSession(userId, topic, level, readingSource, readingQuestions)
                : repo.createSession(userId, mode, topic, target, level, queueIds);
        long turnId = repo.addTurn(id, "TUTOR", opening, null, null, null, null, firstQuestionId, null);
        var session = owned(userId, id);
        return new StartResponse(view(session), turnView(repo.findTurn(turnId, id).orElseThrow()), llm.simulated());
    }

    public AnswerResponse answer(long userId, long sessionId, AnswerRequest req) {
        var session = owned(userId, sessionId);
        if (!"ACTIVE".equals(session.status())) {
            throw ApiException.conflict("La lezione è già conclusa.");
        }
        String text = req.text() == null ? "" : req.text().strip();
        if (text.isEmpty()) {
            throw ApiException.badRequest("La risposta è vuota.");
        }
        if (text.length() > MAX_ANSWER_CHARS) {
            throw ApiException.badRequest("La risposta è troppo lunga (massimo " + MAX_ANSWER_CHARS + " caratteri).");
        }
        String inputMode = "VOICE".equalsIgnoreCase(req.inputMode()) ? "VOICE" : "TEXT";
        var turns = repo.turns(sessionId);
        var lastTutor = lastTutor(turns);
        int level = profiles.load(userId).level();
        var ids = queue(session);

        usage.assertAllowed();
        String prompt = replyPrompt(session, turns, lastTutor, text, level, ids);
        var res = llm.call("reply", Prompts.get("tutor-reply"), prompt, TutorReply.class);
        usage.record(userId, "reply", res.tokensIn(), res.tokensOut(), res.simulated());
        TutorReply reply = res.value();
        String reaction = reply == null || reply.reaction() == null || reply.reaction().isBlank() ? "Thank you."
                : reply.reaction().strip();
        String follow = reply == null || reply.followUpQuestion() == null ? "" : reply.followUpQuestion().strip();

        Long qid = lastTutor == null ? null : lastTutor.questionId();
        long userTurnId = repo.addTurn(sessionId, "USER", text, inputMode, req.sttConfidence(), req.latencyMs(),
                req.hintLevel(), qid, "PENDING");

        String utterance;
        int pos = session.queuePos();
        int followups = session.followups();
        boolean finished = false;
        Long nextQid = qid;
        if (!session.mode().equals("FREE")) {
            if (!follow.isEmpty() && followups < 1) {
                utterance = reaction + " " + follow;
                followups++;
            } else {
                pos++;
                followups = 0;
                if (pos < ids.size()) {
                    String nextText;
                    if (session.mode().equals("READING")) {
                        nextText = questions(session).get(pos);
                        nextQid = null;
                    } else {
                        var q = content.find(ids.get(pos)).orElseThrow();
                        nextQid = q.id();
                        nextText = q.term();
                    }
                    utterance = reaction + " Next question: " + nextText;
                } else {
                    finished = true;
                    utterance = reaction + " That was the last question. Well done! Say \"end lesson\" when you "
                            + "are ready for your summary.";
                }
            }
            repo.advance(sessionId, pos, followups);
        } else {
            utterance = reaction + " " + (follow.isEmpty() ? "Can you tell me more?" : follow);
        }
        long tutorTurnId = repo.addTurn(sessionId, "TUTOR", utterance, null, null, null, null, nextQid, null);

        analysis.submit(userId, session, userTurnId, lastTutor == null ? "" : lastTutor.text(), text,
                levelLabel(level));

        return new AnswerResponse(turnView(repo.findTurn(userTurnId, sessionId).orElseThrow()),
                turnView(repo.findTurn(tutorTurnId, sessionId).orElseThrow()), Math.min(pos, ids.size()), ids.size(),
                finished);
    }

    private String replyPrompt(TutorRepo.SessionRow s, List<TutorRepo.TurnRow> turns, TutorRepo.TurnRow lastTutor,
                               String text, int level, List<Long> ids) {
        var sb = new StringBuilder();
        long userTurns = turns.stream().filter(t -> "USER".equals(t.role())).count() + 1;
        sb.append("CONTEXT: mode=").append(s.mode()).append("; turn=").append(userTurns).append("; learner level=")
                .append(levelLabel(level)).append("; grammar target=")
                .append(s.target() == null ? "none" : s.target()).append("; topic=")
                .append(s.topic() == null ? "none" : s.topic()).append('\n');
        if ("READING".equals(s.mode()) && s.sourceText() != null) {
            sb.append("SOURCE TEXT (the learner answers questions about it): \"\"\"").append(s.sourceText())
                    .append("\"\"\"\n");
        }
        sb.append("QUESTION: ").append(lastTutor == null ? "" : lastTutor.text().replaceAll("\\s+", " ")).append('\n');
        sb.append("RECENT DIALOGUE:\n");
        int from = Math.max(0, turns.size() - 6);
        for (int i = from; i < turns.size(); i++) {
            var t = turns.get(i);
            sb.append("TUTOR".equals(t.role()) ? "Tutor: " : "Learner: ").append(sanitize(t.text()).replaceAll("\\s+", " "))
                    .append('\n');
        }
        sb.append("LEARNER ANSWER: \"\"\"").append(sanitize(text)).append("\"\"\"");
        return sb.toString();
    }

    private static TutorRepo.TurnRow lastTutor(List<TutorRepo.TurnRow> turns) {
        for (int i = turns.size() - 1; i >= 0; i--) {
            if ("TUTOR".equals(turns.get(i).role())) {
                return turns.get(i);
            }
        }
        return null;
    }

    // ---------------------------------------------------------------------------------------------------------------

    public record HintResponse(int level, String text) {
    }

    /** Livello 1: ripete la domanda. Livelli 2 e 3: schema di frase e risposta modello, dal modello. */
    public HintResponse hint(long userId, long sessionId, int level) {
        var session = owned(userId, sessionId);
        if (!"ACTIVE".equals(session.status())) {
            throw ApiException.conflict("La lezione è già conclusa.");
        }
        int lv = Math.max(1, Math.min(3, level));
        var last = lastTutor(repo.turns(sessionId));
        String question = last == null ? "" : last.text();
        if (lv == 1) {
            return new HintResponse(1, question);
        }
        usage.assertAllowed();
        String prompt = "HINT_LEVEL: " + lv + "\nLEARNER LEVEL: " + levelLabel(profiles.load(userId).level())
                + ("READING".equals(session.mode()) && session.sourceText() != null
                ? "\nSOURCE TEXT: \"\"\"" + session.sourceText() + "\"\"\"" : "")
                + "\nQUESTION: " + sanitize(question).replaceAll("\\s+", " ");
        var res = llm.call("hint", Prompts.get("hint"), prompt, HintText.class);
        usage.record(userId, "hint", res.tokensIn(), res.tokensOut(), res.simulated());
        String text = res.value() == null || res.value().text() == null ? "" : res.value().text().strip();
        return new HintResponse(lv, text);
    }

    public Translation translate(long userId, String text) {
        String in = sanitize(text);
        if (in.isEmpty()) {
            throw ApiException.badRequest("Il testo è vuoto.");
        }
        if (in.length() > 300) {
            throw ApiException.badRequest("Per la traduzione usa una frase breve (massimo 300 caratteri).");
        }
        usage.assertAllowed();
        var res = llm.call("translate", Prompts.get("translate"), "INPUT: \"\"\"" + in + "\"\"\"", Translation.class);
        usage.record(userId, "translate", res.tokensIn(), res.tokensOut(), res.simulated());
        return res.value();
    }

    // ---------------------------------------------------------------------------------------------------------------

    public SessionDetail end(long userId, long sessionId) {
        var session = owned(userId, sessionId);
        if ("ACTIVE".equals(session.status())) {
            awaitAnalyses(sessionId);
            var rows = repo.turns(sessionId);
            Debrief d = debriefService.build(userId, session, rows);
            var views = rows.stream().map(this::turnView).toList();
            String md = MarkdownExporter.render(session, views, d, props.timezone(), levelLabel(session.levelStart()));
            repo.endSession(sessionId, json.writeValueAsString(d), md);
        }
        return detail(userId, sessionId);
    }

    /** Aspetta (fino a 10 secondi) le analisi ancora in corso, per non perdere le ultime correzioni. */
    private void awaitAnalyses(long sessionId) {
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            boolean pending = repo.turns(sessionId).stream().anyMatch(t -> "PENDING".equals(t.analysisStatus()));
            if (!pending) {
                return;
            }
            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    public SessionDetail detail(long userId, long sessionId) {
        var s = owned(userId, sessionId);
        Debrief d = null;
        if (s.debriefJson() != null) {
            d = json.readValue(s.debriefJson(), Debrief.class);
        }
        return new SessionDetail(view(s), repo.turns(sessionId).stream().map(this::turnView).toList(), d,
                "READING".equals(s.mode()) ? s.sourceText() : null);
    }

    public List<SessionView> list(long userId) {
        return repo.listSessions(userId, 100).stream().map(this::view).toList();
    }

    /** Ricerca per data (giorni nel fuso dell'app), modalità, contesto (argomento o struttura), stato e parole chiave. */
    public List<SessionView> search(long userId, java.time.LocalDate from, java.time.LocalDate to, String mode,
                                    String context, String status, String q) {
        var zone = props.timezone();
        if (from != null && to != null && to.isBefore(from)) {
            throw ApiException.badRequest("La data finale precede quella iniziale.");
        }
        var filter = new TutorRepo.SessionFilter(
                from == null ? null : from.atStartOfDay(zone).toOffsetDateTime(),
                to == null ? null : to.plusDays(1).atStartOfDay(zone).toOffsetDateTime(),
                blankToNull(mode), blankToNull(context), blankToNull(status), blankToNull(q));
        return repo.searchSessions(userId, filter, 200).stream().map(this::view).toList();
    }

    public List<String> contexts(long userId) {
        return repo.contexts(userId);
    }

    public TurnView turn(long userId, long sessionId, long turnId) {
        owned(userId, sessionId);
        return turnView(repo.findTurn(turnId, sessionId).orElseThrow(() -> ApiException.notFound("Risposta")));
    }

    public String markdown(long userId, long sessionId) {
        var s = owned(userId, sessionId);
        if (s.summaryMd() == null) {
            throw ApiException.conflict("La lezione non è ancora conclusa: chiudila per ottenere il riepilogo.");
        }
        return s.summaryMd();
    }

    public void delete(long userId, long sessionId) {
        owned(userId, sessionId);
        repo.deleteSession(sessionId);
    }

    // ---------------------------------------------------------------------------------------------------------------

    private SessionView view(TutorRepo.SessionRow s) {
        return new SessionView(s.id(), s.mode(), s.topic(), s.target(), s.levelStart(), s.status(),
                Math.min(s.queuePos(), queue(s).size()), queue(s).size(), s.startedAt().toString(),
                s.endedAt() == null ? null : s.endedAt().toString());
    }

    TurnView turnView(TutorRepo.TurnRow t) {
        TurnAnalysis a = null;
        if (t.analysisJson() != null) {
            try {
                a = json.readValue(t.analysisJson(), TurnAnalysis.class);
            } catch (RuntimeException ignored) {
                // analisi illeggibile: la risposta resta visibile senza correzioni
            }
        }
        return new TurnView(t.id(), t.seq(), t.role(), t.text(), t.inputMode(), t.sttConfidence(), t.latencyMs(),
                t.hintLevel(), t.analysisStatus(), a);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
