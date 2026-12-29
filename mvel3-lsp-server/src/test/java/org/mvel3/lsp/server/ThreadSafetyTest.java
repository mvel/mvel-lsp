package org.mvel3.lsp.server;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import org.eclipse.lsp4j.CompletionParams;
import org.eclipse.lsp4j.DefinitionParams;
import org.eclipse.lsp4j.DidChangeTextDocumentParams;
import org.eclipse.lsp4j.DidCloseTextDocumentParams;
import org.eclipse.lsp4j.DidOpenTextDocumentParams;
import org.eclipse.lsp4j.DocumentSymbolParams;
import org.eclipse.lsp4j.FoldingRangeRequestParams;
import org.eclipse.lsp4j.HoverParams;
import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.TextDocumentContentChangeEvent;
import org.eclipse.lsp4j.TextDocumentIdentifier;
import org.eclipse.lsp4j.TextDocumentItem;
import org.eclipse.lsp4j.VersionedTextDocumentIdentifier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.lsp.server.TestHelperMethods.getMvel3LspServerForDocument;

class ThreadSafetyTest {

    private static final String SCRIPT = "var x = \"hello\";\nvar y = x.length();\ny + 1;";

    private static final String CLASS_DOC = """
            class A {
                int count;
                String name = "Ann";
                int len() { return name.length(); }
                void bump() { count = count + 1; }
            }
            """;

    private Mvel3LspDocumentService service;
    private ExecutorService executor;

    @BeforeEach
    void setUp() {
        Mvel3LspServer server = getMvel3LspServerForDocument("");
        service = server.getTextDocumentService();
        executor = Executors.newFixedThreadPool(8);
    }

    @AfterEach
    void tearDown() throws Exception {
        executor.shutdownNow();
        executor.awaitTermination(5, TimeUnit.SECONDS);
    }

    private void open(String uri, String text) {
        service.didOpen(new DidOpenTextDocumentParams(new TextDocumentItem(uri, "mvel3", 1, text)));
    }

    private void change(String uri, int version, String text) {
        service.didChange(new DidChangeTextDocumentParams(
                new VersionedTextDocumentIdentifier(uri, version),
                List.of(new TextDocumentContentChangeEvent(text))));
    }

    // ---- concurrent requests on the same document ---------------------------------------------------

    @RepeatedTest(3)
    void concurrentHoverOnSameDocument() throws Exception {
        open("file:///hover.mvel", SCRIPT);
        int threads = 8;
        CyclicBarrier barrier = new CyclicBarrier(threads);
        AtomicInteger completed = new AtomicInteger();

        List<CompletableFuture<Void>> futures = IntStream.range(0, threads).mapToObj(i ->
                CompletableFuture.runAsync(() -> {
                    try {
                        barrier.await(5, TimeUnit.SECONDS);
                        service.hover(new HoverParams(
                                new TextDocumentIdentifier("file:///hover.mvel"),
                                new Position(1, 10))).join();
                        completed.incrementAndGet();
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                }, executor)).toList();

        CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
        assertThat(completed.get()).isEqualTo(threads);
    }

    @RepeatedTest(3)
    void concurrentCompletionOnSameDocument() throws Exception {
        open("file:///comp.mvel", "var x = \"hello\";\nx.");
        int threads = 8;
        CyclicBarrier barrier = new CyclicBarrier(threads);
        AtomicInteger completed = new AtomicInteger();

        List<CompletableFuture<Void>> futures = IntStream.range(0, threads).mapToObj(i ->
                CompletableFuture.runAsync(() -> {
                    try {
                        barrier.await(5, TimeUnit.SECONDS);
                        service.completion(new CompletionParams(
                                new TextDocumentIdentifier("file:///comp.mvel"),
                                new Position(1, 2))).join();
                        completed.incrementAndGet();
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                }, executor)).toList();

        CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
        assertThat(completed.get()).isEqualTo(threads);
    }

    // ---- document changes during analysis -----------------------------------------------------------

    @RepeatedTest(3)
    void changeWhileRequestsAreInProgress() throws Exception {
        open("file:///changing.mvel", SCRIPT);
        AtomicInteger errors = new AtomicInteger();

        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            int version = i + 2;
            futures.add(CompletableFuture.runAsync(() -> {
                try {
                    service.hover(new HoverParams(
                            new TextDocumentIdentifier("file:///changing.mvel"),
                            new Position(1, 10))).join();
                } catch (Exception e) {
                    errors.incrementAndGet();
                }
            }, executor));
            futures.add(CompletableFuture.runAsync(() -> {
                try {
                    change("file:///changing.mvel", version,
                            "var x = " + version + ";\nvar y = x + 1;");
                } catch (Exception e) {
                    errors.incrementAndGet();
                }
            }, executor));
        }

        CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
        assertThat(errors.get()).isZero();
    }

    // ---- concurrent requests across multiple documents ----------------------------------------------

    @RepeatedTest(3)
    void concurrentRequestsAcrossDocuments() throws Exception {
        int documents = 5;
        for (int i = 0; i < documents; i++) {
            open("file:///doc" + i + ".mvel",
                    "var x" + i + " = \"hello\";\nx" + i + ".length();");
        }

        AtomicInteger completed = new AtomicInteger();
        CyclicBarrier barrier = new CyclicBarrier(documents);

        List<CompletableFuture<Void>> futures = IntStream.range(0, documents).mapToObj(i ->
                CompletableFuture.runAsync(() -> {
                    try {
                        barrier.await(5, TimeUnit.SECONDS);
                        service.hover(new HoverParams(
                                new TextDocumentIdentifier("file:///doc" + i + ".mvel"),
                                new Position(0, 5))).join();
                        completed.incrementAndGet();
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                }, executor)).toList();

        CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
        assertThat(completed.get()).isEqualTo(documents);
    }

    // ---- mixed operations ---------------------------------------------------------------------------

    @RepeatedTest(3)
    void mixedOperationsUnderLoad() throws Exception {
        open("file:///mixed.mvel", CLASS_DOC);
        AtomicInteger errors = new AtomicInteger();
        int operations = 20;

        List<CompletableFuture<Void>> futures = IntStream.range(0, operations).mapToObj(i ->
                CompletableFuture.runAsync(() -> {
                    try {
                        var doc = new TextDocumentIdentifier("file:///mixed.mvel");
                        switch (i % 4) {
                            case 0 -> service.hover(new HoverParams(doc, new Position(3, 25))).join();
                            case 1 -> service.documentSymbol(new DocumentSymbolParams(doc)).join();
                            case 2 -> service.foldingRange(new FoldingRangeRequestParams(doc)).join();
                            case 3 -> service.definition(new DefinitionParams(doc, new Position(4, 20))).join();
                        }
                    } catch (Exception e) {
                        errors.incrementAndGet();
                    }
                }, executor)).toList();

        CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
        assertThat(errors.get()).isZero();
    }

    // ---- open/close lifecycle -----------------------------------------------------------------------

    @Test
    void openCloseReopenWhileQuerying() throws Exception {
        AtomicInteger errors = new AtomicInteger();

        for (int round = 0; round < 5; round++) {
            open("file:///lifecycle.mvel", "var x = " + round + ";\nx + 2;");

            List<CompletableFuture<Void>> queries = IntStream.range(0, 4).mapToObj(i ->
                    CompletableFuture.runAsync(() -> {
                        try {
                            service.hover(new HoverParams(
                                    new TextDocumentIdentifier("file:///lifecycle.mvel"),
                                    new Position(0, 5))).join();
                        } catch (Exception e) {
                            errors.incrementAndGet();
                        }
                    }, executor)).toList();

            CompletableFuture.allOf(queries.toArray(CompletableFuture[]::new)).join();
            service.didClose(new DidCloseTextDocumentParams(
                    new TextDocumentIdentifier("file:///lifecycle.mvel")));
        }

        assertThat(errors.get()).isZero();
    }

    // ---- rapid-fire changes -------------------------------------------------------------------------

    @Test
    void rapidFireChanges() throws Exception {
        open("file:///rapid.mvel", "var x = 1;");
        AtomicInteger errors = new AtomicInteger();

        for (int i = 0; i < 20; i++) {
            int version = i + 2;
            change("file:///rapid.mvel", version, "var x = " + version + ";\nx + " + version + ";");
        }

        List<CompletableFuture<Void>> queries = IntStream.range(0, 4).mapToObj(i ->
                CompletableFuture.runAsync(() -> {
                    try {
                        service.hover(new HoverParams(
                                new TextDocumentIdentifier("file:///rapid.mvel"),
                                new Position(0, 5))).join();
                    } catch (Exception e) {
                        errors.incrementAndGet();
                    }
                }, executor)).toList();

        CompletableFuture.allOf(queries.toArray(CompletableFuture[]::new)).join();
        assertThat(errors.get()).isZero();
    }

    // ---- deadlock detection -------------------------------------------------------------------------

    @Test
    void noDeadlockUnderContention() throws Exception {
        open("file:///deadlock.mvel", SCRIPT);
        int threads = 8;
        CyclicBarrier barrier = new CyclicBarrier(threads);
        AtomicInteger completed = new AtomicInteger();

        List<CompletableFuture<Void>> futures = IntStream.range(0, threads).mapToObj(i ->
                CompletableFuture.runAsync(() -> {
                    try {
                        barrier.await(5, TimeUnit.SECONDS);
                        var doc = new TextDocumentIdentifier("file:///deadlock.mvel");
                        service.hover(new HoverParams(doc, new Position(0, 5))).join();
                        service.documentSymbol(new DocumentSymbolParams(doc)).join();
                        completed.incrementAndGet();
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                }, executor)).toList();

        CompletableFuture<Void> all = CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new));
        all.get(60, TimeUnit.SECONDS);
        assertThat(completed.get()).isEqualTo(threads);
    }
}
