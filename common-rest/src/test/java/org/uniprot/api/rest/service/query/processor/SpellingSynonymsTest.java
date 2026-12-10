package org.uniprot.api.rest.service.query.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SpellingSynonymsTest {
    private static final String FILE_PROPERTY = "spelling.synonyms.file";

    @TempDir Path tempDirectory;

    @Test
    void loadsConfiguredExternalFileInsteadOfBundledDefaults() throws Exception {
        Path externalFile = tempDirectory.resolve("custom-synonyms.txt");
        Files.writeString(externalFile, "custom,variant\n");
        String previousValue = System.getProperty(FILE_PROPERTY);

        try {
            System.setProperty(FILE_PROPERTY, externalFile.toString());

            Map<String, String> synonyms = SpellingSynonyms.loadConfiguredSynonyms();

            assertEquals("variant", synonyms.get("custom"));
            assertEquals("custom", synonyms.get("variant"));
            assertFalse(synonyms.containsKey("tumour"));
        } finally {
            if (previousValue == null) {
                System.clearProperty(FILE_PROPERTY);
            } else {
                System.setProperty(FILE_PROPERTY, previousValue);
            }
        }
    }

    @Test
    void usesBundledFileWhenNoExternalFileIsConfigured() {
        Map<String, String> synonyms = SpellingSynonyms.loadSynonyms(null);

        assertEquals("tumor", synonyms.get("tumour"));
        assertEquals("tumour", synonyms.get("tumor"));
    }
}
