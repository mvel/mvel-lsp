package org.mvel3.benchmarks;

import org.eclipse.lsp4j.Position;
import org.mvel3.completion.Mvel3CompletionHelper;
import org.mvel3.completion.ProjectClasses;
import org.openjdk.jmh.annotations.*;

import java.util.concurrent.TimeUnit;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(1)
@State(Scope.Benchmark)
public class CompletionBenchmark {

    @Param({"10", "100", "500", "1000"})
    int documentLines;

    private Mvel3CompletionHelper helper;
    private String document;
    private Position caretPosition;

    @Setup(Level.Trial)
    public void setup() {
        ProjectClasses project = BenchmarkDocuments.createProjectClasses();
        helper = new Mvel3CompletionHelper(project);
        document = BenchmarkDocuments.scriptOfSize(documentLines);
        caretPosition = BenchmarkDocuments.caretPositionInMiddle(document);
    }

    @Benchmark
    public Object completion() {
        return helper.getCompletionItems(document, caretPosition);
    }
}
