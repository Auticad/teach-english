package io.github.auticad.teachenglish.tutor;

import io.github.auticad.teachenglish.ai.LlmGateway;
import io.github.auticad.teachenglish.ai.Prompts;
import io.github.auticad.teachenglish.tutor.TutorDtos.Comprehension;
import io.github.auticad.teachenglish.tutor.TutorDtos.Correction;
import io.github.auticad.teachenglish.tutor.TutorDtos.Debrief;
import io.github.auticad.teachenglish.tutor.TutorDtos.DebriefAi;
import io.github.auticad.teachenglish.tutor.TutorDtos.DebriefStats;
import io.github.auticad.teachenglish.tutor.TutorDtos.NewWord;
import io.github.auticad.teachenglish.tutor.TutorDtos.TurnAnalysis;
import io.github.auticad.teachenglish.usage.UsageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/**
 * Riepilogo finale. Le parti misurabili (errori, parole nuove, statistiche) sono calcolate dai dati salvati; il
 * modello aggiunge solo il testo discorsivo. Se il modello non risponde, il riepilogo resta valido, senza la parte discorsiva.
 */
@Service
public class DebriefService {

    private static final Logger log = LoggerFactory.getLogger(DebriefService.class);

    private final TutorRepo repo;
    private final LlmGateway llm;
    private final UsageService usage;
    private final JsonMapper json;

    public DebriefService(TutorRepo repo, LlmGateway llm, UsageService usage, JsonMapper json) {
        this.repo = repo;
        this.llm = llm;
        this.usage = usage;
        this.json = json;
    }

    public Debrief build(long userId, TutorRepo.SessionRow session, List<TutorRepo.TurnRow> turns) {
        List<Correction> corrections = repo.corrections(session.id());
        var userTurns = turns.stream().filter(t -> "USER".equals(t.role())).toList();

        var words = new LinkedHashMap<String, NewWord>();
        for (var t : userTurns) {
            TurnAnalysis a = parse(t.analysisJson());
            if (a != null && a.newWords() != null) {
                for (NewWord w : a.newWords()) {
                    words.putIfAbsent(w.term().toLowerCase(Locale.ROOT), w);
                }
            }
        }
        var newWords = words.values().stream().limit(12).toList();

        var verbs = new ArrayList<String>();
        for (Correction c : corrections) {
            if ("TENSE".equals(c.category())) {
                String line = c.original() + " → " + c.corrected()
                        + (c.explanationIt() == null || c.explanationIt().isBlank() ? "" : " — " + c.explanationIt());
                if (!verbs.contains(line)) {
                    verbs.add(line);
                }
            }
        }

        int hints = (int) userTurns.stream().filter(t -> t.hintLevel() != null && t.hintLevel() > 0).count();
        Double stt = userTurns.stream().filter(t -> t.sttConfidence() != null)
                .mapToDouble(TutorRepo.TurnRow::sttConfidence).average().stream().boxed().findFirst().orElse(null);
        Long lat = userTurns.stream().filter(t -> t.latencyMs() != null).mapToLong(TutorRepo.TurnRow::latencyMs)
                .average().stream().mapToLong(Math::round).boxed().findFirst().orElse(null);
        int major = (int) corrections.stream().filter(c -> "MAJOR".equals(c.severity())).count();
        var stats = new DebriefStats(userTurns.size(), hints, stt, lat, corrections.size(), major);

        DebriefAi ai = narrative(userId, session.mode(), stats, corrections, userTurns);
        verbs.addAll(ai.extraVerbsToReview() == null ? List.of() : ai.extraVerbsToReview());
        return new Debrief(ai.summaryIt(), ai.strengthsIt() == null ? List.of() : ai.strengthsIt(), newWords,
                verbs.stream().limit(12).toList(), ai.speakingTips() == null ? List.of() : ai.speakingTips(), stats,
                corrections, comprehension(session, userTurns));
    }

    /** Solo per la lettura: quante risposte erano giuste rispetto al testo, contate dalle analisi salvate. */
    private Comprehension comprehension(TutorRepo.SessionRow session, List<TutorRepo.TurnRow> userTurns) {
        if (!"READING".equals(session.mode())) {
            return null;
        }
        int ok = 0, partly = 0, wrong = 0;
        for (var t : userTurns) {
            TurnAnalysis a = parse(t.analysisJson());
            String v = a == null ? null : a.contentCheck();
            if ("CORRECT".equals(v)) {
                ok++;
            } else if ("PARTLY".equals(v)) {
                partly++;
            } else if ("WRONG".equals(v)) {
                wrong++;
            }
        }
        return new Comprehension(ok, partly, wrong, ok + partly + wrong);
    }

    private DebriefAi narrative(long userId, String mode, DebriefStats stats, List<Correction> corrections,
                                List<TutorRepo.TurnRow> userTurns) {
        if (stats.userTurns() == 0) {
            return fallback(stats);
        }
        try {
            usage.assertAllowed();
            var sb = new StringBuilder("MODE: ").append(mode).append("\nSTATS: answers=").append(stats.userTurns()).append("; hintsUsed=")
                    .append(stats.hintsUsed()).append("; corrections=").append(stats.correctionCount())
                    .append("; major=").append(stats.majorCount()).append("\nCORRECTIONS:\n");
            corrections.stream().limit(15).forEach(c -> sb.append("- ").append(c.category()).append(": ")
                    .append(c.original()).append(" -> ").append(c.corrected()).append('\n'));
            sb.append("LEARNER ANSWERS:\n");
            int budget = 2500;
            for (var t : userTurns) {
                String line = "- " + TutorService.sanitize(t.text()).replaceAll("\\s+", " ") + "\n";
                if (line.length() > budget) {
                    break;
                }
                budget -= line.length();
                sb.append(line);
            }
            var res = llm.call("debrief", Prompts.get("debrief"), sb.toString(), DebriefAi.class);
            usage.record(userId, "debrief", res.tokensIn(), res.tokensOut(), res.simulated());
            DebriefAi v = res.value();
            return v == null || v.summaryIt() == null ? fallback(stats) : v;
        } catch (RuntimeException e) {
            log.warn("Riepilogo discorsivo non disponibile: {}", e.toString());
            return fallback(stats);
        }
    }

    private static DebriefAi fallback(DebriefStats s) {
        String text = s.userTurns() == 0 ? "Lezione chiusa senza risposte."
                : "Lezione completata: " + s.userTurns() + " risposte e " + s.correctionCount()
                + " correzioni. Il riepilogo discorsivo non è disponibile in questo momento.";
        return new DebriefAi(text, List.of(), List.of(
                "Speak in complete sentences, even short ones (parla con frasi complete, anche brevi)."), List.of());
    }

    private TurnAnalysis parse(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return json.readValue(s, TurnAnalysis.class);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
