package io.github.auticad.teachenglish.content;

import io.github.auticad.teachenglish.common.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Revisione del materiale importato: elenco con filtri, modifica, approvazione. */
@RestController
@RequestMapping("/api/content")
public class ContentController {

    public record Page(List<ContentRepo.Item> items, long total, int page, int size) {
    }

    public record Patch(@Pattern(regexp = "DRAFT|APPROVED|REJECTED") String status,
                        @Size(min = 1, max = 500) String term, @Size(max = 800) String translation,
                        @Size(max = 800) String example) {
    }

    private final ContentRepo repo;

    public ContentController(ContentRepo repo) {
        this.repo = repo;
    }

    @GetMapping
    Page list(@RequestParam(required = false) String kind, @RequestParam(required = false) String status,
              @RequestParam(required = false) String confidence, @RequestParam(required = false) String q,
              @RequestParam(required = false) String target, @RequestParam(defaultValue = "0") int page,
              @RequestParam(defaultValue = "50") int size) {
        int sz = Math.max(1, Math.min(size, 200));
        int pg = Math.max(0, page);
        var f = new ContentRepo.Filter(kind, status, confidence, q, target);
        return new Page(repo.list(f, sz, pg * sz), repo.count(f), pg, sz);
    }

    @GetMapping("/stats")
    List<Map<String, Object>> stats() {
        return repo.stats();
    }

    @PatchMapping("/{id}")
    ContentRepo.Item patch(@PathVariable long id, @Valid @RequestBody Patch body) {
        repo.find(id).orElseThrow(() -> ApiException.notFound("Elemento"));
        repo.update(id, body.status(), body.term(), body.translation(), body.example());
        return repo.find(id).orElseThrow();
    }

    @PostMapping("/approve-high")
    Map<String, Integer> approveHigh(@RequestParam(required = false) String kind) {
        return Map.of("approved", repo.approveAllHigh(kind));
    }
}
