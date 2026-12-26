package org.mvel3.lsp.server;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import org.eclipse.lsp4j.Diagnostic;
import org.eclipse.lsp4j.PublishDiagnosticsParams;
import org.mvel3.completion.SyntaxErrors;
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

    private record Version(String text, Integer number) {
    }

    private final Map<String, Version> current = new ConcurrentHashMap<>();
    private final Consumer<PublishDiagnosticsParams> publisher;
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "mvel-document-checker");
        thread.setDaemon(true);
        return thread;
    });

    DocumentChecker(Consumer<PublishDiagnosticsParams> publisher) {
        this.publisher = publisher;
    }

    void opened(String uri, String text, Integer version) {
        schedule(uri, new Version(text, version), 0);
    }

    void changed(String uri, String text, Integer version) {
        schedule(uri, new Version(text, version), PAUSE_MILLIS);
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
            if (current.get(uri) == version) {
                publisher.accept(new PublishDiagnosticsParams(uri, diagnostics, version.number()));
            }
        } catch (RuntimeException | StackOverflowError e) {
            logger.warn("Checking {} failed", uri, e);
        }
    }
}
