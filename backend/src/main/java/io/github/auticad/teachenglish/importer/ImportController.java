package io.github.auticad.teachenglish.importer;

import io.github.auticad.teachenglish.auth.CurrentUser;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

@RestController
@RequestMapping("/api/admin/import")
public class ImportController {

    private final CourseImporter importer;
    private final CurrentUser currentUser;

    public ImportController(CourseImporter importer, CurrentUser currentUser) {
        this.importer = importer;
        this.currentUser = currentUser;
    }

    /** {@code replace=true}: aggiorna anche gli elementi già importati con il testo corretto. */
    @PostMapping("/run")
    CourseImporter.Report run(@RequestParam(defaultValue = "false") boolean replace) throws IOException {
        return importer.run(currentUser.id(), replace);
    }

    @GetMapping("/last")
    ResponseEntity<String> last() {
        String json = importer.lastReportJson();
        return json == null ? ResponseEntity.noContent().build()
                : ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(json);
    }
}
