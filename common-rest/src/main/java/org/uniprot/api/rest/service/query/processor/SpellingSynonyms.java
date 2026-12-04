package org.uniprot.api.rest.service.query.processor;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

final class SpellingSynonyms {
    private static final String RESOURCE = "/spelling-synonyms.txt";
    private static final Map<String, String> SYNONYMS = loadSynonyms();

    private SpellingSynonyms() {}

    static String synonymFor(String term) {
        return SYNONYMS.get(term.toLowerCase(Locale.ROOT));
    }

    private static Map<String, String> loadSynonyms() {
        InputStream resource = SpellingSynonyms.class.getResourceAsStream(RESOURCE);
        if (resource == null) {
            throw new IllegalStateException("Missing spelling synonym resource: " + RESOURCE);
        }

        Map<String, String> synonyms = new HashMap<>();
        try (BufferedReader reader =
                new BufferedReader(new InputStreamReader(resource, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }

                String[] variants = line.split(",");
                if (variants.length != 2) {
                    throw new IllegalStateException("Invalid spelling synonym entry: " + line);
                }
                String first = variants[0].trim().toLowerCase(Locale.ROOT);
                String second = variants[1].trim().toLowerCase(Locale.ROOT);
                synonyms.put(first, second);
                synonyms.put(second, first);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Unable to load spelling synonyms", e);
        }
        return synonyms;
    }
}
