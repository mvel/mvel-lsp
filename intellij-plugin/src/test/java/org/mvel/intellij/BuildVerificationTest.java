package org.mvel.intellij;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class BuildVerificationTest {

    private static Path distDir;

    @BeforeAll
    static void findDistribution() {
        distDir = Path.of("build/distributions");
        if (!Files.isDirectory(distDir)) {
            distDir = Path.of("intellij-plugin/build/distributions");
        }
    }

    @Test
    void distribution_zip_exists() {
        assertTrue(Files.isDirectory(distDir),
            "Distribution directory not found — run 'gradlew buildPlugin' first");
        boolean hasZip = false;
        try (DirectoryStream<Path> stream =
                 Files.newDirectoryStream(distDir, "*.zip")) {
            hasZip = stream.iterator().hasNext();
        } catch (IOException e) {
            fail("Cannot read distribution directory: " + e.getMessage());
        }
        assertTrue(hasZip,
            "No plugin ZIP found in " + distDir);
    }

    @Test
    void server_jar_present_in_maven_target() throws IOException {
        Path serverJar = Path.of(
            "mvel3-lsp-server/target/mvel3-lsp-server-jar-with-dependencies.jar");
        if (!Files.exists(serverJar)) {
            serverJar = Path.of(
                "../mvel3-lsp-server/target/mvel3-lsp-server-jar-with-dependencies.jar");
        }
        assertTrue(Files.exists(serverJar),
            "Server fat JAR not found — run './mvn clean install' first");
        assertTrue(Files.size(serverJar) > 0,
            "Server fat JAR is empty");
    }

    @Test
    void plugin_jar_contains_plugin_xml() throws IOException {
        Path pluginJar = findPluginJar();
        if (pluginJar == null) return;

        try (var jarFs = java.nio.file.FileSystems.newFileSystem(pluginJar)) {
            Path pluginXml = jarFs.getPath("META-INF/plugin.xml");
            assertTrue(Files.exists(pluginXml),
                "Plugin JAR must contain META-INF/plugin.xml");
        }
    }

    @Test
    void plugin_jar_contains_icon() throws IOException {
        Path pluginJar = findPluginJar();
        if (pluginJar == null) return;

        try (var jarFs = java.nio.file.FileSystems.newFileSystem(pluginJar)) {
            Path icon = jarFs.getPath("icons/mvel.svg");
            assertTrue(Files.exists(icon),
                "Plugin JAR must contain icons/mvel.svg");
        }
    }

    @Test
    void textmate_grammar_resource_in_plugin_jar() throws IOException {
        Path pluginJar = findPluginJar();
        if (pluginJar == null) return;

        try (var jarFs = java.nio.file.FileSystems.newFileSystem(pluginJar)) {
            Path grammar = jarFs.getPath(
                "textmate/syntaxes/mvel3.tmLanguage.json");
            assertTrue(Files.exists(grammar),
                "Plugin JAR must contain textmate/syntaxes/mvel3.tmLanguage.json");
        }
    }

    private static Path findPluginJar() throws IOException {
        Path libDir = Path.of("build/libs");
        if (!Files.isDirectory(libDir)) {
            libDir = Path.of("intellij-plugin/build/libs");
        }
        if (!Files.isDirectory(libDir)) {
            fail("Build libs directory not found — run 'gradlew jar' first");
            return null;
        }
        try (DirectoryStream<Path> stream =
                 Files.newDirectoryStream(libDir, "mvel3-intellij-plugin-*.jar")) {
            for (Path jar : stream) {
                String name = jar.getFileName().toString();
                if (!name.contains("searchableOptions")) {
                    return jar;
                }
            }
        }
        fail("Plugin JAR not found in " + libDir);
        return null;
    }
}
