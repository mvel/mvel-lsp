package org.mvel3.completion;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import javassist.ClassPath;

/**
 * The classes of a jar. The jar is only open while something is read from it: on Windows an open
 * jar cannot be deleted or replaced, and then the project could not be built while it is edited.
 */
final class JarClasses implements ClassPath {

    private static final String SUFFIX = ".class";

    private final Path jar;
    /** The entries that are class files. */
    private final Set<String> entries;

    JarClasses(Path jar) throws IOException {
        this.jar = jar;
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            entries = zip.stream().map(ZipEntry::getName).filter(name -> name.endsWith(SUFFIX)).collect(Collectors.toUnmodifiableSet());
        }
    }

    private static String entryOf(String className) {
        return className.replace('.', '/') + SUFFIX;
    }

    boolean contains(String className) {
        return entries.contains(entryOf(className));
    }

    @Override
    public InputStream openClassfile(String className) {
        if (!contains(className)) {
            return null;
        }
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry entry = zip.getEntry(entryOf(className));
            return entry == null ? null : new ByteArrayInputStream(zip.getInputStream(entry).readAllBytes());
        } catch (IOException e) {
            return null; // the jar was deleted, or is being written
        }
    }

    @Override
    public URL find(String className) {
        try {
            return contains(className) ? new URL("jar:" + jar.toUri() + "!/" + entryOf(className)) : null;
        } catch (MalformedURLException e) {
            return null;
        }
    }
}
