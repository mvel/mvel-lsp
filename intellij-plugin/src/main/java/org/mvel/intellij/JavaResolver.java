package org.mvel.intellij;

import java.nio.file.Path;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class JavaResolver {

    static final int OLDEST_JAVA = 17;

    private static final Pattern VERSION_PATTERN =
        Pattern.compile("version \"(?:1\\.)?(\\d+)");

    private JavaResolver() {}

    public static String resolve(String settingHome, String envJavaHome) {
        String home = firstNonEmpty(settingHome, envJavaHome);
        return home != null
            ? Path.of(home, "bin", "java").toString()
            : "java";
    }

    public static OptionalInt majorVersion(String output) {
        Matcher m = VERSION_PATTERN.matcher(output);
        return m.find()
            ? OptionalInt.of(Integer.parseInt(m.group(1)))
            : OptionalInt.empty();
    }

    private static String firstNonEmpty(String... candidates) {
        for (String c : candidates) {
            if (c != null && !c.isBlank()) return c;
        }
        return null;
    }
}
