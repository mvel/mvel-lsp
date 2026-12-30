package org.mvel3.benchmarks;

import org.mvel3.completion.SyntaxErrors;
import org.openjdk.jmh.annotations.*;

import java.util.concurrent.TimeUnit;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(1)
@State(Scope.Benchmark)
public class SyntaxErrorsBenchmark {

    @Param({"10", "100", "500", "1000"})
    int documentLines;

    private String document;

    @Setup(Level.Trial)
    public void setup() {
        document = BenchmarkDocuments.scriptOfSize(documentLines);
    }

    @Benchmark
    public Object syntaxErrors() {
        return SyntaxErrors.of(document);
    }
}
