package org.mvel.intellij;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class Mvel3CommandServerProviderTest {

    @Test
    void buildCommands_uses_resolved_java_and_jar_flag() {
        Path jar = Path.of("/plugins/mvel3/server/mvel3-lsp-server-jar-with-dependencies.jar");
        List<String> cmds = Mvel3CommandServerProvider.buildCommands(
            "/opt/jdk-21", null, jar);
        assertEquals(3, cmds.size());
        assertEquals("/opt/jdk-21/bin/java", cmds.get(0));
        assertEquals("-jar", cmds.get(1));
        assertEquals(jar.toString(), cmds.get(2));
    }

    @Test
    void buildCommands_falls_back_to_env_java_home() {
        Path jar = Path.of("/server.jar");
        List<String> cmds = Mvel3CommandServerProvider.buildCommands(
            "", "/env/jdk", jar);
        assertEquals("/env/jdk/bin/java", cmds.get(0));
    }

    @Test
    void buildCommands_falls_back_to_path_java() {
        Path jar = Path.of("/server.jar");
        List<String> cmds = Mvel3CommandServerProvider.buildCommands(
            null, null, jar);
        assertEquals("java", cmds.get(0));
    }

    @Test
    void buildCommands_setting_takes_priority_over_env() {
        Path jar = Path.of("/server.jar");
        List<String> cmds = Mvel3CommandServerProvider.buildCommands(
            "/setting/jdk", "/env/jdk", jar);
        assertEquals("/setting/jdk/bin/java", cmds.get(0));
    }

    @Test
    void buildCommands_preserves_jar_path_with_spaces() {
        Path jar = Path.of("/my plugins/mvel3/server/server.jar");
        List<String> cmds = Mvel3CommandServerProvider.buildCommands(
            null, null, jar);
        assertEquals(jar.toString(), cmds.get(2));
    }

    @Test
    void server_jar_name_matches_maven_assembly_convention() {
        assertEquals("mvel3-lsp-server-jar-with-dependencies.jar",
            Mvel3CommandServerProvider.SERVER_JAR_NAME);
    }
}
