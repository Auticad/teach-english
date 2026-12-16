package io.github.auticad.teachenglish.tutor;

import io.github.auticad.teachenglish.auth.CurrentUser;
import io.github.auticad.teachenglish.content.ContentRepo;
import io.github.auticad.teachenglish.tutor.TutorDtos.AnswerRequest;
import io.github.auticad.teachenglish.tutor.TutorDtos.AnswerResponse;
import io.github.auticad.teachenglish.tutor.TutorDtos.SessionDetail;
import io.github.auticad.teachenglish.tutor.TutorDtos.SessionView;
import io.github.auticad.teachenglish.tutor.TutorDtos.StartRequest;
import io.github.auticad.teachenglish.tutor.TutorDtos.StartResponse;
import io.github.auticad.teachenglish.tutor.TutorDtos.Translation;
import io.github.auticad.teachenglish.tutor.TutorDtos.TurnView;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class SessionController {

    public record TranslateRequest(@NotBlank @Size(max = 300) String text) {
    }

    private final TutorService tutor;
    private final CurrentUser currentUser;
    private final ContentRepo content;
    private final ReadingService reading;

    public SessionController(TutorService tutor, CurrentUser currentUser, ContentRepo content,
                             ReadingService reading) {
        this.tutor = tutor;
        this.currentUser = currentUser;
        this.content = content;
        this.reading = reading;
    }

    @PostMapping("/sessions")
    @ResponseStatus(HttpStatus.CREATED)
    StartResponse start(@RequestBody StartRequest body) {
        return tutor.start(currentUser.id(), body);
    }

    /**
     * Elenco e ricerca delle lezioni. Tutti i parametri sono facoltativi e si combinano:
     * date (AAAA-MM-GG, estremi inclusi), modalità, contesto (argomento o struttura), stato, parole chiave.
     */
    @GetMapping("/sessions")
    List<SessionView> list(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                           @RequestParam(required = false) String mode, @RequestParam(required = false) String context,
                           @RequestParam(required = false) String status, @RequestParam(required = false) String q) {
        return tutor.search(currentUser.id(), from, to, mode, context, status, q);
    }

    /** Valori disponibili per il filtro «contesto». */
    @GetMapping("/sessions/contexts")
    List<String> contexts() {
        return tutor.contexts(currentUser.id());
    }

    /** Strutture grammaticali con domande approvate: alimenta la scelta all'avvio di una lezione. */
    @GetMapping("/sessions/targets")
    Map<String, Object> targets() {
        return Map.of("targets", content.approvedTargets(), "approvedQuestions", content.approvedQuestionCount());
    }

    @GetMapping("/sessions/{id}")
    SessionDetail detail(@PathVariable long id) {
        return tutor.detail(currentUser.id(), id);
    }

    @PostMapping("/sessions/{id}/answer")
    AnswerResponse answer(@PathVariable long id, @RequestBody AnswerRequest body) {
        return tutor.answer(currentUser.id(), id, body);
    }

    /** Il frontend lo interroga a intervalli finché lo stato non è DONE o FAILED. */
    @GetMapping("/sessions/{id}/turns/{turnId}")
    TurnView turn(@PathVariable long id, @PathVariable long turnId) {
        return tutor.turn(currentUser.id(), id, turnId);
    }

    @PostMapping("/sessions/{id}/hint")
    TutorService.HintResponse hint(@PathVariable long id, @RequestParam(defaultValue = "1") int level) {
        return tutor.hint(currentUser.id(), id, level);
    }

    @PostMapping("/sessions/{id}/end")
    SessionDetail end(@PathVariable long id) {
        return tutor.end(currentUser.id(), id);
    }

    @DeleteMapping("/sessions/{id}")
    ResponseEntity<Void> delete(@PathVariable long id) {
        tutor.delete(currentUser.id(), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/sessions/{id}/export.md")
    ResponseEntity<byte[]> export(@PathVariable long id) {
        var detail = tutor.detail(currentUser.id(), id);
        String md = tutor.markdown(currentUser.id(), id);
        String date = detail.session().startedAt().substring(0, 10);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "markdown", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("teach-english-" + date + "-" + id + ".md").build().toString())
                .body(md.getBytes(StandardCharsets.UTF_8));
    }

    @PostMapping("/tutor/translate")
    Translation translate(@RequestBody TranslateRequest body) {
        return tutor.translate(currentUser.id(), body.text());
    }

    /** Legge il testo da una foto o da uno screenshot (JSON con mime e dati in base64). */
    @PostMapping("/reading/extract")
    ReadingService.ExtractResponse extract(@RequestBody ReadingService.ExtractRequest body) {
        return reading.extract(currentUser.id(), body);
    }
}
