package org.mvel3.benchmarks;

import org.eclipse.lsp4j.Position;
import org.mvel3.completion.Mvel3Document;
import org.mvel3.completion.ProjectClasses;
import org.openjdk.jmh.annotations.*;

import java.util.concurrent.TimeUnit;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(1)
@State(Scope.Benchmark)
public class DefinitionBenchmark {

    @Param({"10", "100", "500", "1000"})
    int documentLines;

    private ProjectClasses project;
    private String document;
    private Position position;

    @Setup(Level.Trial)
    public void setup() {
        project = BenchmarkDocuments.createProjectClasses();
        document = BenchmarkDocuments.scriptOfSize(documentLines);
        position = BenchmarkDocuments.caretPositionInMiddle(document);
    }

    @Benchmark
    public Object definition() {
        return new Mvel3Document(document, project).definition(position, "file:///bench.mvel");
    }
}
