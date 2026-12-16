package io.github.auticad.teachenglish.tutor;

import io.github.auticad.teachenglish.ai.LlmGateway;
import io.github.auticad.teachenglish.ai.Prompts;
import io.github.auticad.teachenglish.common.ApiException;
import io.github.auticad.teachenglish.config.AppProperties;
import io.github.auticad.teachenglish.tutor.TutorDtos.Correction;
import io.github.auticad.teachenglish.tutor.TutorDtos.NewWord;
import io.github.auticad.teachenglish.tutor.TutorDtos.TurnAnalysis;
import io.github.auticad.teachenglish.usage.UsageService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Analisi di ogni risposta dell'utente (errori, parole nuove). Corre in parallelo alla conversazione: il tutor
 * risponde subito, le correzioni arrivano dopo e il frontend le richiede a intervalli.
 */
@Service
public class AnalysisService {

    private static final Logger log = LoggerFactory.getLogger(AnalysisService.class);
    private static final int MAX_CORRECTIONS = 5;

    private final LlmGateway llm;
    private final UsageService usage;
    private final TutorRepo repo;
    private final JsonMapper json;
    private final AppProperties props;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public AnalysisService(LlmGateway llm, UsageService usage, TutorRepo repo, JsonMapper json, AppProperties props) {
        this.llm = llm;
        this.usage = usage;
        this.repo = repo;
        this.json = json;
        this.props = props;
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
    }

    public void submit(long userId, TutorRepo.SessionRow session, long turnId, String question, String answer,
                       String levelLabel) {
        Runnable job = () -> run(userId, session, turnId, question, answer, levelLabel);
        if (props.ai().syncAnalysis()) {
            job.run();
        } else {
            executor.submit(job);
        }
    }

    void run(long userId, TutorRepo.SessionRow session, long turnId, String question, String answer,
             String levelLabel) {
        try {
            usage.assertAllowed();
            boolean reading = "READING".equals(session.mode());
            String prompt = "CONTEXT: level=" + levelLabel + "; grammar target=" + nullToNone(session.target())
                    + (reading ? "; reading comprehension=yes" : "") + "\n"
                    + (reading && session.sourceText() != null
                    ? "SOURCE TEXT: \"\"\"" + session.sourceText() + "\"\"\"\n" : "")
                    + "QUESTION ASKED: " + oneLine(question) + "\n"
                    + "LEARNER ANSWER: \"\"\"" + TutorService.sanitize(answer) + "\"\"\"";
            var res = llm.call("analysis", Prompts.get("turn-analysis"), prompt, TurnAnalysis.class);
            usage.record(userId, "analysis", res.tokensIn(), res.tokensOut(), res.simulated());
            TurnAnalysis a = clean(res.value(), reading);
            repo.setAnalysis(turnId, "DONE", json.writeValueAsString(a));
            for (Correction c : a.corrections()) {
                repo.addCorrection(turnId, session.id(), c);
            }
        } catch (ApiException e) {
            repo.setAnalysis(turnId, "FAILED", failure(e.getMessage()));
        } catch (RuntimeException e) {
            log.warn("Analisi della risposta {} non riuscita: {}", turnId, e.toString());
            repo.setAnalysis(turnId, "FAILED", failure("Analisi non disponibile per questa risposta."));
        }
    }

    private String failure(String message) {
        return json.writeValueAsString(new TurnAnalysis(List.of(), List.of(), "NO", 0, message, null, null));
    }

    static TurnAnalysis clean(TurnAnalysis a) {
        return clean(a, false);
    }

    /** Il giudizio sul contenuto esiste solo nelle lezioni di lettura e solo con un valore noto. */
    static TurnAnalysis clean(TurnAnalysis a, boolean reading) {
        var cs = new ArrayList<Correction>();
        if (a != null && a.corrections() != null) {
            for (Correction c : a.corrections()) {
                if (c != null && c.original() != null && !c.original().isBlank() && c.corrected() != null
                        && !c.corrected().isBlank() && !c.original().equalsIgnoreCase(c.corrected())
                        && cs.size() < MAX_CORRECTIONS) {
                    cs.add(c);
                }
            }
        }
        var ws = new ArrayList<NewWord>();
        if (a != null && a.newWords() != null) {
            for (NewWord w : a.newWords()) {
                if (w != null && w.term() != null && !w.term().isBlank() && ws.size() < 3) {
                    ws.add(w);
                }
            }
        }
        return new TurnAnalysis(cs, ws, a == null || a.targetUsed() == null ? "NO" : a.targetUsed(),
                a == null ? 0 : Math.max(0, Math.min(5, a.difficulty())), a == null ? null : a.noteIt(),
                reading ? contentCheck(a) : null,
                reading && a != null && a.contentFeedbackIt() != null && !a.contentFeedbackIt().isBlank()
                        ? a.contentFeedbackIt().strip() : null);
    }

    private static String contentCheck(TurnAnalysis a) {
        if (a == null || a.contentCheck() == null) {
            return null;
        }
        String v = a.contentCheck().strip().toUpperCase(java.util.Locale.ROOT);
        return v.equals("CORRECT") || v.equals("PARTLY") || v.equals("WRONG") ? v : null;
    }

    private static String nullToNone(String s) {
        return s == null || s.isBlank() ? "none" : s;
    }

    private static String oneLine(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").trim();
    }
}
