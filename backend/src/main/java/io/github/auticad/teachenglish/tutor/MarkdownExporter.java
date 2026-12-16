package io.github.auticad.teachenglish.tutor;

import io.github.auticad.teachenglish.tutor.TutorDtos.Correction;
import io.github.auticad.teachenglish.tutor.TutorDtos.Debrief;
import io.github.auticad.teachenglish.tutor.TutorDtos.NewWord;
import io.github.auticad.teachenglish.tutor.TutorDtos.TurnView;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/** Trascrizione della lezione in markdown, con intestazione YAML: si apre in Obsidian, Notion o un editor. */
public final class MarkdownExporter {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private MarkdownExporter() {
    }

    static String cell(String s) {
        return s == null ? "" : s.replace("|", "\\|").replaceAll("\\s*\\R\\s*", " ").trim();
    }

    private static String yaml(String s) {
        return "\"" + (s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"")) + "\"";
    }

    public static String render(TutorRepo.SessionRow s, List<TurnView> turns, Debrief d, ZoneId zone,
                                String levelLabel) {
        var started = s.startedAt().atZoneSameInstant(zone);
        var sb = new StringBuilder();
        sb.append("---\n");
        sb.append("title: ").append(yaml("Lezione di inglese " + DATE.format(started))).append('\n');
        sb.append("date: ").append(DATE.format(started)).append('\n');
        sb.append("time: ").append(TIME.format(started)).append('\n');
        sb.append("mode: ").append(s.mode().toLowerCase(Locale.ROOT)).append('\n');
        if (s.topic() != null && !s.topic().isBlank()) sb.append("topic: ").append(yaml(s.topic())).append('\n');
        if (s.target() != null && !s.target().isBlank()) sb.append("target: ").append(yaml(s.target())).append('\n');
        sb.append("level: ").append(levelLabel).append('\n');
        sb.append("answers: ").append(d.stats().userTurns()).append('\n');
        sb.append("corrections: ").append(d.stats().correctionCount()).append('\n');
        sb.append("tags: [inglese, teach-english]\n");
        sb.append("---\n\n");
        sb.append("# Lezione di inglese del ").append(DATE.format(started)).append("\n\n");

        sb.append("## Riepilogo\n\n").append(d.summaryIt() == null ? "" : d.summaryIt()).append("\n\n");
        if (d.strengthsIt() != null && !d.strengthsIt().isEmpty()) {
            sb.append("Punti di forza:\n\n");
            d.strengthsIt().forEach(x -> sb.append("- ").append(x).append('\n'));
            sb.append('\n');
        }

        if ("READING".equals(s.mode()) && s.sourceText() != null) {
            sb.append("## Testo letto\n\n");
            for (String line : s.sourceText().split("\\R")) {
                sb.append("> ").append(line).append('\n');
            }
            sb.append('\n');
            if (d.comprehension() != null && d.comprehension().total() > 0) {
                var c = d.comprehension();
                sb.append("Comprensione: ").append(c.correct()).append(" risposte corrette, ").append(c.partly())
                        .append(" parziali, ").append(c.wrong()).append(" da rivedere (su ").append(c.total())
                        .append(").\n\n");
            }
        }

        sb.append("## Dialogo\n\n");
        for (TurnView t : turns) {
            sb.append("**").append("TUTOR".equals(t.role()) ? "Tutor" : "Tu").append(":** ").append(t.text().strip())
                    .append("\n\n");
            if ("USER".equals(t.role()) && t.analysis() != null && t.analysis().contentFeedbackIt() != null) {
                sb.append("> Contenuto: ").append(cell(t.analysis().contentFeedbackIt())).append("\n\n");
            }
            if ("USER".equals(t.role()) && t.analysis() != null && t.analysis().corrections() != null) {
                for (Correction c : t.analysis().corrections()) {
                    sb.append("> Correzione: «").append(c.original()).append("» → «").append(c.corrected())
                            .append("»");
                    if (c.explanationIt() != null && !c.explanationIt().isBlank()) {
                        sb.append(" — ").append(c.explanationIt());
                    }
                    sb.append("\n\n");
                }
            }
        }

        sb.append("## Errori e correzioni\n\n");
        if (d.corrections().isEmpty()) {
            sb.append("Nessun errore rilevato in questa lezione.\n\n");
        } else {
            sb.append("| Categoria | Detto | Corretto | Spiegazione |\n|---|---|---|---|\n");
            for (Correction c : d.corrections()) {
                sb.append("| ").append(cell(c.category())).append(" | ").append(cell(c.original())).append(" | ")
                        .append(cell(c.corrected())).append(" | ").append(cell(c.explanationIt())).append(" |\n");
            }
            sb.append('\n');
        }

        sb.append("## Parole e frasi nuove\n\n");
        if (d.newWords().isEmpty()) {
            sb.append("Nessuna parola nuova segnalata.\n\n");
        } else {
            for (NewWord w : d.newWords()) {
                sb.append("- **").append(w.term()).append("** — ").append(w.translationIt() == null ? "" : w.translationIt())
                        .append('\n');
            }
            sb.append('\n');
        }

        sb.append("## Verbi e tempi da ripassare\n\n");
        if (d.verbsAndTenses().isEmpty()) {
            sb.append("Nessun tempo verbale da ripassare in particolare.\n\n");
        } else {
            d.verbsAndTenses().forEach(x -> sb.append("- ").append(x).append('\n'));
            sb.append('\n');
        }

        sb.append("## Consigli per parlare meglio\n\n");
        d.speakingTips().forEach(x -> sb.append("- ").append(x).append('\n'));
        sb.append("\nNota: la pronuncia non viene valutata, perché il riconoscimento vocale restituisce solo il testo. ")
                .append("Un testo corretto indica che sei stato comprensibile.\n");
        return sb.toString();
    }
}
