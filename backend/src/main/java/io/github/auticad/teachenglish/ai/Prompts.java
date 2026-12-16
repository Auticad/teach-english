package io.github.auticad.teachenglish.ai;

import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;

/** Istruzioni fisse per il modello, tenute come file in src/main/resources/prompts. */
public final class Prompts {

    private static final ConcurrentHashMap<String, String> CACHE = new ConcurrentHashMap<>();

    private Prompts() {
    }

    public static String get(String name) {
        return CACHE.computeIfAbsent(name, n -> {
            try (var in = new ClassPathResource("prompts/" + n + ".txt").getInputStream()) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }
}
