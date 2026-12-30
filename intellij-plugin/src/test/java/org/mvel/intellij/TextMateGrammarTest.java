package org.mvel.intellij;

import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class TextMateGrammarTest {

    private static final String GRAMMAR_RESOURCE =
        "/textmate/syntaxes/mvel3.tmLanguage.json";

    @Test
    void grammar_file_exists_on_classpath() {
        try (InputStream is = getClass().getResourceAsStream(GRAMMAR_RESOURCE)) {
            assertNotNull(is,
                "TextMate grammar not found at " + GRAMMAR_RESOURCE);
        } catch (IOException e) {
            fail("Failed to check grammar resource: " + e.getMessage());
        }
    }

    @Test
    void grammar_is_valid_json() throws IOException {
        try (InputStream is = getClass().getResourceAsStream(GRAMMAR_RESOURCE)) {
            assertNotNull(is);
            String content = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            assertDoesNotThrow(() -> JsonParser.parseString(content),
                "TextMate grammar must be valid JSON");
        }
    }

    @Test
    void grammar_has_required_top_level_keys() throws IOException {
        try (InputStream is = getClass().getResourceAsStream(GRAMMAR_RESOURCE)) {
            assertNotNull(is);
            String content = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            var json = JsonParser.parseString(content).getAsJsonObject();
            assertTrue(json.has("scopeName"),
                "Grammar must have 'scopeName' key");
            assertTrue(json.has("patterns"),
                "Grammar must have 'patterns' key");
        }
    }

    @Test
    void grammar_matches_canonical_vscode_copy() throws IOException {
        String pluginGrammar;
        try (InputStream is = getClass().getResourceAsStream(GRAMMAR_RESOURCE)) {
            assertNotNull(is);
            pluginGrammar = new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }

        Path canonicalPath = Path.of("client/syntaxes/mvel3.tmLanguage.json");
        if (!Files.exists(canonicalPath)) {
            canonicalPath = Path.of("../client/syntaxes/mvel3.tmLanguage.json");
        }
        if (!Files.exists(canonicalPath)) {
            fail("Canonical grammar not found at client/syntaxes/ — " +
                "run this test from the mvel-lsp root or intellij-plugin/ dir");
        }

        String canonical = Files.readString(canonicalPath, StandardCharsets.UTF_8);
        assertEquals(canonical, pluginGrammar,
            "Plugin grammar has drifted from the canonical VS Code copy at " +
            canonicalPath);
    }

    @Test
    void package_json_exists_on_classpath() {
        try (InputStream is = getClass().getResourceAsStream(
                "/textmate/package.json")) {
            assertNotNull(is,
                "TextMate package.json not found — required by TextMate API");
        } catch (IOException e) {
            fail("Failed to check package.json resource: " + e.getMessage());
        }
    }
}
