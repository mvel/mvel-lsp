package org.mvel3.lsp.server;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;

import org.eclipse.lsp4j.Diagnostic;
import org.eclipse.lsp4j.PublishDiagnosticsParams;
import org.mvel3.completion.ProjectClasses;
import org.mvel3.completion.SyntaxErrors;
import org.mvel3.completion.TypeErrors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Checks documents in the background and publishes what is wrong with them.
 * <p>
 * A change is checked when the typing pauses. One thread does all the work, so the results for
 * a document are published in the order of its versions, and a result for a version that has been
 * replaced in the meantime is not published.
 */
final class DocumentChecker {

    private static final Logger logger = LoggerFactory.getLogger(DocumentChecker.class);

    private static final long PAUSE_MILLIS = 250;
    /** A build changes many files, one after the other. */
    private static final long PAUSE_AFTER_FILE_CHANGE_MILLIS = 1000;

    /** Compared by identity: a new one replaces the one before even if nothing in it has changed. */
    private static final class Version {
        private final String text;
        private final Integer number;

        Version(String text, Integer number) {
            this.text = text;
            this.number = number;
        }

        String text() {
            return text;
        }

        Integer number() {
            return number;
        }
    }

    private final Map<String, Version> current = new ConcurrentHashMap<>();
    private final Consumer<PublishDiagnosticsParams> publisher;
    private final Function<String, ProjectClasses> projects;
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "mvel-document-checker");
        thread.setDaemon(true);
        return thread;
    });

    /** @param projects gives the classes that are known for the document with a URI */
    DocumentChecker(Consumer<PublishDiagnosticsParams> publisher, Function<String, ProjectClasses> projects) {
        this.publisher = publisher;
        this.projects = projects;
    }

    void opened(String uri, String text, Integer version) {
        schedule(uri, new Version(text, version), 0);
    }

    void changed(String uri, String text, Integer version) {
        schedule(uri, new Version(text, version), PAUSE_MILLIS);
    }

    /** Checks all open documents again, because the classes that they use may have changed. */
    void classesChanged() {
        current.forEach((uri, version) -> {
            Version again = new Version(version.text(), version.number());
            if (current.replace(uri, version, again)) { // or else it was closed, or changed and will be checked anyway
                executor.schedule(() -> check(uri, again), PAUSE_AFTER_FILE_CHANGE_MILLIS, TimeUnit.MILLISECONDS);
            }
        });
    }

    /** Takes the errors of a document away; the editor keeps them otherwise. */
    void closed(String uri) {
        current.remove(uri);
        executor.execute(() -> {
            if (!current.containsKey(uri)) { // it may have been opened again
                publisher.accept(new PublishDiagnosticsParams(uri, List.of()));
            }
        });
    }

    private void schedule(String uri, Version version, long delayMillis) {
        current.put(uri, version);
        executor.schedule(() -> check(uri, version), delayMillis, TimeUnit.MILLISECONDS);
    }

    private void check(String uri, Version version) {
        if (current.get(uri) != version) {
            return;
        }
        try {
            List<Diagnostic> diagnostics = SyntaxErrors.of(version.text());
            if (diagnostics.isEmpty()) {
                diagnostics = TypeErrors.of(version.text(), projects.apply(uri), () -> current.get(uri) == version);
            }
            if (current.get(uri) == version) {
                publisher.accept(new PublishDiagnosticsParams(uri, diagnostics, version.number()));
            }
        } catch (RuntimeException | StackOverflowError e) {
            logger.warn("Checking {} failed", uri, e);
        }
    }
}
