package io.github.auticad.teachenglish.tutor;

import java.util.List;

/** Tipi scambiati con il modello e con il frontend. */
public final class TutorDtos {

    private TutorDtos() {
    }

    // ---- risposte strutturate del modello ----
    public record TutorReply(String reaction, String followUpQuestion) {
    }

    public record Correction(String category, String original, String corrected, String explanationIt,
                             String severity) {
    }

    public record NewWord(String term, String translationIt) {
    }

    /**
     * contentCheck e contentFeedbackIt compaiono solo nelle lezioni di lettura: la risposta è giusta rispetto al testo?
     * (CORRECT, PARTLY, WRONG; vuoti altrove).
     */
    public record TurnAnalysis(List<Correction> corrections, List<NewWord> newWords, String targetUsed,
                               int difficulty, String noteIt, String contentCheck, String contentFeedbackIt) {
    }

    /** Testo letto da un'immagine (risposta del modello) con un'eventuale avvertenza in italiano. */
    public record ImageText(String text, String noteIt) {
    }

    public record HintText(String text) {
    }

    public record Translation(String english, String tipIt) {
    }

    public record DebriefAi(String summaryIt, List<String> strengthsIt, List<String> speakingTips,
                            List<String> extraVerbsToReview) {
    }

    public record Questions(List<String> questions) {
    }

    // ---- API ----
    public record StartRequest(String mode, String topic, String target, Integer count, String text) {
    }

    public record AnswerRequest(String text, String inputMode, Double sttConfidence, Long latencyMs,
                                Integer hintLevel) {
    }

    public record TurnView(long id, int seq, String role, String text, String inputMode, Double sttConfidence,
                           Long latencyMs, Integer hintLevel, String analysisStatus, TurnAnalysis analysis) {
    }

    public record SessionView(long id, String mode, String topic, String target, int levelStart, String status,
                              int queuePos, int queueTotal, String startedAt, String endedAt) {
    }

    public record StartResponse(SessionView session, TurnView tutorTurn, boolean simulated) {
    }

    public record AnswerResponse(TurnView userTurn, TurnView tutorTurn, int queuePos, int queueTotal,
                                 boolean queueFinished) {
    }

    public record SessionDetail(SessionView session, List<TurnView> turns, Debrief debrief, String sourceText) {
    }

    public record DebriefStats(int userTurns, int hintsUsed, Double avgSttConfidence, Long avgLatencyMs,
                               int correctionCount, int majorCount) {
    }

    /** Esito della comprensione in una lezione di lettura: quante risposte erano giuste rispetto al testo. */
    public record Comprehension(int correct, int partly, int wrong, int total) {
    }

    public record Debrief(String summaryIt, List<String> strengthsIt, List<NewWord> newWords,
                          List<String> verbsAndTenses, List<String> speakingTips, DebriefStats stats,
                          List<Correction> corrections, Comprehension comprehension) {
    }
}
