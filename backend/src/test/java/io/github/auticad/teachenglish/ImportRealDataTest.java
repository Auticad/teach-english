package io.github.auticad.teachenglish;

import io.github.auticad.teachenglish.importer.CourseImporter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/** Esegue l'importatore sui file reali incorporati e stampa il rapporto, per controllarlo a occhio. */
@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = {"spring.application.name=import-real-data",
        "spring.datasource.url=jdbc:h2:mem:importreal;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"})
class ImportRealDataTest {

    @Autowired
    CourseImporter importer;

    @Autowired
    io.github.auticad.teachenglish.content.ContentRepo repo;

    @Test
    void importa_i_file_reali_ed_e_ripetibile() throws Exception {
        var first = importer.run(1L);
        System.out.println("SUMMARY read=" + first.filesRead() + " skipped=" + first.filesSkipped().size() + " found="
                + first.found() + " inserted=" + first.inserted() + " dup=" + first.duplicates());
        System.out.println("SUMMARY byKind=" + first.insertedByKind());
        System.out.println("SUMMARY byStatus=" + first.insertedByStatus());
        System.out.println("SUMMARY discarded=" + first.discarded());
        var sb = new StringBuilder();
        for (var kind : new String[]{"QUESTION", "VOCAB", "SENTENCE", "VERB"}) {
            var all = repo.list(new io.github.auticad.teachenglish.content.ContentRepo.Filter(kind, null, null, null, null), 5000, 0);
            for (var it : all) {
                sb.append(kind).append('\t').append(it.status()).append('/').append(it.confidence()).append('\t')
                        .append(it.term()).append('\t').append(it.translation()).append('\t').append(it.example())
                        .append('\t').append(it.extra()).append('\t').append(it.target()).append('\t')
                        .append(it.sourceRef()).append('\n');
            }
        }
        java.nio.file.Files.writeString(java.nio.file.Path.of("/tmp/import-dump.tsv"), sb.toString(),
                java.nio.charset.StandardCharsets.UTF_8);
        for (String kind : new String[]{"QUESTION", "VOCAB", "SENTENCE", "VERB"}) {
            for (String conf : new String[]{"HIGH", "LOW"}) {
                var f = new io.github.auticad.teachenglish.content.ContentRepo.Filter(kind, "DRAFT", conf, null, null);
                long n = repo.count(f);
                System.out.println("SAMPLE " + kind + "/" + conf + " draft=" + n);
                var all = repo.list(f, 200, 0);
                for (int i = 0; i < all.size(); i += Math.max(1, all.size() / 7)) {
                    var it = all.get(i);
                    System.out.println("SAMPLE   [" + it.subtype() + "] " + it.term() + " | " + it.translation() + " | "
                            + it.example() + " | " + it.target() + " | " + it.sourceRef());
                }
            }
        }
        assertThat(importer.unusedReviewRules()).as("righe di revisione che non trovano più nessun elemento").isEmpty();
        assertThat(first.insertedByStatus().keySet()).as("dopo la revisione tutto è approvato").allMatch(k -> k.startsWith("APPROVED"));
        var everything = new java.util.ArrayList<io.github.auticad.teachenglish.content.ContentRepo.Item>();
        for (var kind : new String[]{"QUESTION", "VOCAB", "SENTENCE", "VERB"}) {
            everything.addAll(repo.list(new io.github.auticad.teachenglish.content.ContentRepo.Filter(kind, null, null, null, null), 5000, 0));
        }
        var residues = java.util.regex.Pattern.compile("-->|->|\\*|^>|👉|\\p{So}|\\s{2,}|\\.{3,}|^(Italiano|Question|Domanda|Risposta)\\s*:",
                java.util.regex.Pattern.CASE_INSENSITIVE);
        var knownTypos = java.util.Set.of("poin out", "mmake", "fraello", "escamazione", "esgerando", "passso", "rispopsta",
                "cvourse", "mettre", "perchè", "hang mon", "so matter", "nuone", "atesta", "citta ");
        for (var it : everything) {
            for (String field : new String[]{it.term(), it.translation(), it.example()}) {
                if (field == null) {
                    continue;
                }
                assertThat(residues.matcher(field).find()).as("residuo di formattazione in: " + field).isFalse();
                for (String typo : knownTypos) {
                    assertThat(field.toLowerCase()).as("refuso noto in: " + field).doesNotContain(typo);
                }
            }
            assertThat(it.status()).isEqualTo("APPROVED");
            if (it.kind().equals("QUESTION")) {
                assertThat(it.term()).as("domanda senza punto interrogativo").endsWith("?");
            }
        }
        assertThat(first.filesRead()).isGreaterThan(100);
        assertThat(first.insertedByKind().getOrDefault("QUESTION", 0)).isGreaterThan(100);
        assertThat(first.insertedByKind().getOrDefault("VOCAB", 0)).isGreaterThan(150);
        assertThat(first.insertedByKind().getOrDefault("VERB", 0)).isGreaterThan(50);
        var second = importer.run(1L);
        assertThat(second.inserted()).as("seconda esecuzione: nessun inserimento").isZero();
        assertThat(second.duplicates()).isEqualTo(second.found());
    }
}
