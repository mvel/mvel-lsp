package org.mvel3.benchmarks;

import org.mvel3.completion.ProjectClasses;
import org.mvel3.completion.TypeErrors;
import org.openjdk.jmh.annotations.*;

import java.util.concurrent.TimeUnit;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(1)
@State(Scope.Benchmark)
public class TypeErrorsBenchmark {

    @Param({"10", "100", "500", "1000"})
    int documentLines;

    private String document;
    private ProjectClasses project;

    @Setup(Level.Trial)
    public void setup() {
        project = BenchmarkDocuments.createProjectClasses();
        document = BenchmarkDocuments.scriptOfSize(documentLines);
    }

    @Benchmark
    public Object typeErrors() {
        return TypeErrors.of(document, project);
    }
}
