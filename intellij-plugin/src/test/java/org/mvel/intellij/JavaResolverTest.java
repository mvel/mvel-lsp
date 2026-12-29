package org.mvel.intellij;

import org.junit.jupiter.api.Test;

import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.*;

class JavaResolverTest {

    @Test
    void resolve_returns_setting_when_set() {
        String result = JavaResolver.resolve("/custom/jdk", null);
        assertEquals("/custom/jdk/bin/java", result);
    }

    @Test
    void resolve_falls_back_to_env_when_setting_empty() {
        String result = JavaResolver.resolve("", "/env/jdk");
        assertEquals("/env/jdk/bin/java", result);
    }

    @Test
    void resolve_falls_back_to_env_when_setting_null() {
        String result = JavaResolver.resolve(null, "/env/jdk");
        assertEquals("/env/jdk/bin/java", result);
    }

    @Test
    void resolve_returns_path_java_when_both_unset() {
        String result = JavaResolver.resolve(null, null);
        assertEquals("java", result);
    }

    @Test
    void resolve_setting_takes_priority_over_env() {
        String result = JavaResolver.resolve("/setting/jdk", "/env/jdk");
        assertEquals("/setting/jdk/bin/java", result);
    }

    @Test
    void majorVersion_parses_modern_format() {
        assertEquals(OptionalInt.of(17),
            JavaResolver.majorVersion("openjdk version \"17.0.2\" 2022-01-18"));
    }

    @Test
    void majorVersion_parses_legacy_1x_format() {
        assertEquals(OptionalInt.of(8),
            JavaResolver.majorVersion("java version \"1.8.0_392\""));
    }

    @Test
    void majorVersion_parses_early_access() {
        assertEquals(OptionalInt.of(27),
            JavaResolver.majorVersion("openjdk version \"27-ea\" 2026-09-16"));
    }

    @Test
    void majorVersion_returns_empty_for_garbage() {
        assertEquals(OptionalInt.empty(),
            JavaResolver.majorVersion("not a version string"));
    }

    @Test
    void majorVersion_accepts_java_17() {
        OptionalInt version = JavaResolver.majorVersion("openjdk version \"17.0.2\"");
        assertTrue(version.isPresent());
        assertTrue(version.getAsInt() >= JavaResolver.OLDEST_JAVA);
    }

    @Test
    void majorVersion_rejects_java_16() {
        OptionalInt version = JavaResolver.majorVersion("openjdk version \"16.0.2\"");
        assertTrue(version.isPresent());
        assertTrue(version.getAsInt() < JavaResolver.OLDEST_JAVA);
    }
}
