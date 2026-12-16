package io.github.auticad.teachenglish.importer;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Riconoscimento grossolano inglese/italiano tramite parole funzionali: basta per separare le due colonne di una coppia. */
public final class Lang {

    public enum L { EN, IT, UNKNOWN }

    private static final Set<String> EN = setOf("the", "an", "and", "or", "but", "is", "are", "was", "were", "be", "been",
            "am", "you", "he", "she", "it", "we", "they", "my", "your", "his", "her", "our", "their", "this", "that",
            "these", "those", "of", "to", "on", "at", "for", "with", "from", "by", "as", "not", "do", "does", "did",
            "have", "has", "had", "will", "would", "can", "could", "should", "what", "when", "where", "who", "why", "how",
            "if", "then", "than", "just", "very", "there", "here", "him", "us", "them", "also", "i'm", "i'll", "i've",
            "i'd", "don't", "doesn't", "didn't", "isn't", "wasn't", "it's", "you're", "we're", "they're", "going",
            "about", "after", "before", "last", "next", "any", "some", "yours", "which", "while", "because");

    private static final Set<String> IT = setOf("il", "lo", "la", "gli", "le", "un", "uno", "una", "e", "o", "ma", "è",
            "sono", "ero", "era", "siamo", "sei", "di", "del", "della", "dei", "delle", "da", "con", "su", "per", "tra",
            "fra", "che", "chi", "come", "quando", "dove", "perché", "se", "non", "mi", "ti", "ci", "vi", "lui", "lei",
            "noi", "voi", "loro", "mio", "tuo", "suo", "nostro", "questo", "quello", "più", "molto", "anche", "ho", "ha",
            "hanno", "abbiamo", "hai", "avevo", "stato", "al", "alla", "allo", "ai", "alle", "nel", "nella", "nei",
            "nelle", "sul", "sulla", "cosa", "quanto", "quanti", "ieri", "oggi", "domani", "stai", "sto", "sta", "fai",
            "faccio", "fa", "ogni", "dopo", "prima", "mentre", "però", "così", "già", "ancora", "sempre", "mai");

    private static final Pattern SPLIT = Pattern.compile("[^\\p{L}'’]+");
    private static final Pattern ACCENT_IT = Pattern.compile("[àèìòù]");

    private static Set<String> setOf(String... words) {
        return new java.util.HashSet<>(Arrays.asList(words));
    }

    private Lang() {
    }

    public static L detect(String text) {
        if (text == null || text.isBlank()) {
            return L.UNKNOWN;
        }
        String t = text.toLowerCase(Locale.ROOT).replace('’', '\'');
        int en = 0;
        int it = 0;
        for (String w : SPLIT.split(t)) {
            if (w.isEmpty()) {
                continue;
            }
            if (EN.contains(w)) {
                en++;
            }
            if (IT.contains(w)) {
                it++;
            }
        }
        var m = ACCENT_IT.matcher(t);
        while (m.find()) {
            it++;
        }
        if (en == it) {
            return L.UNKNOWN;
        }
        return en > it ? L.EN : L.IT;
    }

    public static int words(String s) {
        return (int) Arrays.stream(SPLIT.split(s.trim())).filter(w -> !w.isEmpty()).count();
    }
}
