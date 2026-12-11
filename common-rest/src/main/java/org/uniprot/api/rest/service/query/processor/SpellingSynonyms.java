package org.uniprot.api.rest.service.query.processor;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

final class SpellingSynonyms {
    private static final String RESOURCE = "/spelling-synonyms.txt";
    private static final String FILE_PROPERTY = "spelling.synonyms.file";
    private static final String FILE_ENVIRONMENT_VARIABLE = "SPELLING_SYNONYMS_FILE";

    private SpellingSynonyms() {}

    static String synonymFor(String term) {
        return DefaultSynonyms.SYNONYMS.get(term.toLowerCase(Locale.ROOT));
    }
    
    private static class DefaultSynonyms {
        private static final Map<String, String> SYNONYMS = loadConfiguredSynonyms();
    }

    static Map<String, String> loadSynonyms(String externalFile) {
        Map<String, String> synonyms = new HashMap<>();
        try (BufferedReader reader = openReader(externalFile)) {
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

    static Map<String, String> loadConfiguredSynonyms() {
        return loadSynonyms(configuredFilePath());
    }

    private static BufferedReader openReader(String externalFile) throws IOException {
        if (externalFile != null && !externalFile.isBlank()) {
            return Files.newBufferedReader(Path.of(externalFile), StandardCharsets.UTF_8);
        }

        InputStream resource = SpellingSynonyms.class.getResourceAsStream(RESOURCE);
        if (resource == null) {
            throw new IllegalStateException("Missing spelling synonym resource: " + RESOURCE);
        }
        return new BufferedReader(new InputStreamReader(resource, StandardCharsets.UTF_8));
    }

    private static String configuredFilePath() {
        String systemProperty = System.getProperty(FILE_PROPERTY);
        return systemProperty != null && !systemProperty.isBlank()
                ? systemProperty
                : System.getenv(FILE_ENVIRONMENT_VARIABLE);
    }
}
