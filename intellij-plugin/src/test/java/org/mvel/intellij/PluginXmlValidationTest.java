package org.mvel.intellij;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PluginXmlValidationTest {

    private static Document doc;

    @BeforeAll
    static void parsePluginXml() throws Exception {
        try (InputStream is = PluginXmlValidationTest.class
                .getResourceAsStream("/META-INF/plugin.xml")) {
            assertNotNull(is, "plugin.xml not found on classpath");
            doc = DocumentBuilderFactory.newInstance()
                .newDocumentBuilder().parse(is);
        }
    }

    @Test
    void declares_lsp4ij_dependency() {
        List<String> deps = getTextContents(doc.getElementsByTagName("depends"));
        assertTrue(deps.contains("com.redhat.devtools.lsp4ij"),
            "plugin.xml must declare dependency on com.redhat.devtools.lsp4ij");
    }

    @Test
    void declares_textmate_dependency() {
        List<String> deps = getTextContents(doc.getElementsByTagName("depends"));
        assertTrue(deps.contains("org.jetbrains.plugins.textmate"),
            "plugin.xml must declare dependency on org.jetbrains.plugins.textmate");
    }

    @Test
    void declares_platform_dependency() {
        List<String> deps = getTextContents(doc.getElementsByTagName("depends"));
        assertTrue(deps.contains("com.intellij.modules.platform"),
            "plugin.xml must declare dependency on com.intellij.modules.platform");
    }

    @Test
    void server_id_matches_fileNamePatternMapping_serverId() {
        NodeList servers = doc.getElementsByTagName("server");
        assertTrue(servers.getLength() > 0, "No <server> element found");
        String serverId = ((Element) servers.item(0)).getAttribute("id");

        NodeList mappings = doc.getElementsByTagName("fileNamePatternMapping");
        assertTrue(mappings.getLength() > 0,
            "No <fileNamePatternMapping> element found");
        String mappingServerId =
            ((Element) mappings.item(0)).getAttribute("serverId");

        assertEquals(serverId, mappingServerId,
            "Server id must match fileNamePatternMapping serverId");
    }

    @Test
    void server_factoryClass_names_existing_class() {
        NodeList servers = doc.getElementsByTagName("server");
        String factoryClass =
            ((Element) servers.item(0)).getAttribute("factoryClass");
        assertDoesNotThrow(() -> Class.forName(factoryClass),
            "factoryClass '" + factoryClass + "' must be loadable");
    }

    @Test
    void settings_configurable_names_existing_class() {
        NodeList configurables =
            doc.getElementsByTagName("applicationConfigurable");
        assertTrue(configurables.getLength() > 0,
            "No <applicationConfigurable> element found");
        String instance =
            ((Element) configurables.item(0)).getAttribute("instance");
        assertDoesNotThrow(() -> Class.forName(instance),
            "Settings configurable class '" + instance + "' must be loadable");
    }

    @Test
    void application_service_names_existing_class() {
        NodeList services =
            doc.getElementsByTagName("applicationService");
        assertTrue(services.getLength() > 0,
            "No <applicationService> element found");
        String impl =
            ((Element) services.item(0)).getAttribute("serviceImplementation");
        assertDoesNotThrow(() -> Class.forName(impl),
            "Application service class '" + impl + "' must be loadable");
    }

    @Test
    void textmate_bundle_provider_names_existing_class() {
        NodeList providers =
            doc.getElementsByTagName("textmate.bundleProvider");
        assertTrue(providers.getLength() > 0,
            "No <textmate.bundleProvider> element found");
        String impl =
            ((Element) providers.item(0)).getAttribute("implementation");
        assertDoesNotThrow(() -> Class.forName(impl),
            "TextMate bundle provider class '" + impl + "' must be loadable");
    }

    @Test
    void fileNamePatternMapping_has_mvel_pattern() {
        NodeList mappings = doc.getElementsByTagName("fileNamePatternMapping");
        String patterns =
            ((Element) mappings.item(0)).getAttribute("patterns");
        assertEquals("*.mvel", patterns,
            "fileNamePatternMapping should map *.mvel files");
    }

    @Test
    void fileNamePatternMapping_language_id_is_mvel3() {
        NodeList mappings = doc.getElementsByTagName("fileNamePatternMapping");
        String languageId =
            ((Element) mappings.item(0)).getAttribute("languageId");
        assertEquals("mvel3", languageId,
            "fileNamePatternMapping languageId should be 'mvel3'");
    }

    private static List<String> getTextContents(NodeList nodes) {
        List<String> texts = new ArrayList<>();
        for (int i = 0; i < nodes.getLength(); i++) {
            texts.add(nodes.item(i).getTextContent().trim());
        }
        return texts;
    }
}
