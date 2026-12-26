package org.mvel3.lsp.server;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Asks a build tool for the class path. The tools here are scripts, so that no test needs the network. */
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "the stand-ins for the build tools are shell scripts")
class BuildToolClassPathTest {

    @TempDir
    Path project;

    private void script(String name, String text) throws IOException {
        Path script = Files.writeString(project.resolve(name), "#!/bin/sh\n" + text);
        assertThat(script.toFile().setExecutable(true)).isTrue();
    }

    @Test
    void maven_throughTheWrapperOfTheProject() throws Exception {
        Path jar = Files.createFile(project.resolve("a.jar"));
        // writes the class path where -Dmdep.outputFile says
        script("mvnw", "for a in \"$@\"; do case $a in -Dmdep.outputFile=*) printf '%s' \"" + jar + "\" > \"${a#*=}\";; esac; done\n");
        Path pom = Files.createFile(project.resolve("pom.xml"));

        assertThat(new BuildToolClassPath().of(pom)).containsExactly(jar);
    }

    @Test
    void gradle_throughTheWrapperOfTheProject() throws Exception {
        Path jar = Files.createFile(project.resolve("a.jar"));
        script("gradlew", "for a in \"$@\"; do case $a in -Pmvel3.classPathFile=*) printf '%s' \"" + jar + "\" > \"${a#*=}\";; esac; done\n");
        Path build = Files.createFile(project.resolve("build.gradle"));

        assertThat(new BuildToolClassPath().of(build)).containsExactly(jar);
    }

    @Test
    void aFailure_saysWhatTheToolSaid() throws Exception {
        script("mvnw", "echo '[ERROR] Could not resolve org.pharmacy:model'\nexit 1\n");
        Path pom = Files.createFile(project.resolve("pom.xml"));

        assertThatThrownBy(() -> new BuildToolClassPath().of(pom)).isInstanceOf(IOException.class)
                .hasMessageContaining("Could not resolve org.pharmacy:model");
    }

    @Test
    void theWrapperOfAParentFolder() throws Exception {
        script("mvnw", "for a in \"$@\"; do case $a in -Dmdep.outputFile=*) printf '' > \"${a#*=}\";; esac; done\n");
        Files.createDirectories(project.resolve("module"));
        Path pom = Files.createFile(project.resolve("module/pom.xml"));

        assertThat(new BuildToolClassPath().of(pom)).isEqualTo(List.of());
    }
}
