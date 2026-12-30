package org.mvel3.benchmarks;

import org.mvel3.lsp.server.MvelWorkspaceIndex;
import org.openjdk.jmh.annotations.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(1)
@State(Scope.Benchmark)
public class CrossFileResolutionBenchmark {

    @Param({"10", "50", "100"})
    int workspaceFiles;

    private Path tempDir;
    private MvelWorkspaceIndex preScannedIndex;

    @Setup(Level.Trial)
    public void setup() throws IOException {
        tempDir = Files.createTempDirectory("mvel-bench-workspace");
        BenchmarkDocuments.workspaceOfSize(workspaceFiles, tempDir);
        preScannedIndex = new MvelWorkspaceIndex();
        preScannedIndex.scan(List.of(tempDir));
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
    public Object scan() {
        MvelWorkspaceIndex index = new MvelWorkspaceIndex();
        index.scan(List.of(tempDir));
        return index;
    }

    @Benchmark
    public Object declaration() {
        return preScannedIndex.declaration("pkg0.File0");
    }

    @Benchmark
    public Object references() {
        return preScannedIndex.referencesOf("pkg0.File0");
    }
}
