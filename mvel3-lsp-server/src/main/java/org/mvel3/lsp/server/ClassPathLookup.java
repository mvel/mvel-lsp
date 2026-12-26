package org.mvel3.lsp.server;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Finds out what a build tool puts in the class path of a project. */
@FunctionalInterface
interface ClassPathLookup {

    /**
     * @param buildFile the {@code pom.xml} or Gradle build script of the project
     * @throws IOException with a message for the user, if the build tool does not answer
     */
    List<Path> of(Path buildFile) throws IOException, InterruptedException;
}
