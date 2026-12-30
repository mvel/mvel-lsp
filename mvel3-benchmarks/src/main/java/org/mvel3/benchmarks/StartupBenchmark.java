package org.mvel3.benchmarks;

import org.mvel3.completion.Mvel3CompletionHelper;
import org.mvel3.lsp.server.MvelWorkspaceIndex;
import org.openjdk.jmh.annotations.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;

@BenchmarkMode(Mode.SingleShotTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 0)
@Measurement(iterations = 5)
@Fork(1)
@State(Scope.Benchmark)
public class StartupBenchmark {

    @Param({"10", "50", "100"})
    int workspaceFiles;

    private Path tempDir;

    @Setup(Level.Trial)
    public void setup() throws IOException {
        tempDir = Files.createTempDirectory("mvel-bench-startup");
        BenchmarkDocuments.workspaceOfSize(workspaceFiles, tempDir);
    }

    @TearDown(Level.Trial)
    public void teardown() throws IOException {
        if (tempDir != null) {
            Files.walk(tempDir)
                    .sorted(Comparator.reverseOrder())
                    .forEach(p -> p.toFile().delete());
        }
    }

    @Benchmark
    public Object helperDefaultConstruction() {
        return new Mvel3CompletionHelper();
    }

    @Benchmark
    public Object helperWithProjectConstruction() {
        return new Mvel3CompletionHelper(BenchmarkDocuments.createProjectClasses());
    }

    @Benchmark
    public Object workspaceScan() {
        MvelWorkspaceIndex index = new MvelWorkspaceIndex();
        index.scan(List.of(tempDir));
        return index;
    }
}
