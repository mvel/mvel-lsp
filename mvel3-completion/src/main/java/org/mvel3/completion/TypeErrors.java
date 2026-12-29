package org.mvel3.completion;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedMethodDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedReferenceTypeDeclaration;
import com.github.javaparser.resolution.model.SymbolReference;
import org.eclipse.lsp4j.Diagnostic;
import org.eclipse.lsp4j.DiagnosticSeverity;
import org.mvel3.completion.CaretContext.DocumentKind;
import org.mvel3.completion.JavaCheck.Problem;
import org.mvel3.completion.MarkedJava.Place;
import org.mvel3.completion.MarkedJava.StatementPlace;
import org.mvel3.completion.MvelToJava.LambdaPlace;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What MVEL's compiler does not accept in a document that parses: names that are not known, and
 * values of the wrong type.
 * <p>
 * The compiler makes Java of a document and gives that to the Java compiler, and so it is done here
 * ({@link MvelToJava}, {@link JavaCheck}). What the Java compiler finds is reported where the
 * document has what the Java was made from ({@link MarkedJava}), if it can be said without knowing
 * that Java ({@link JavaMessages}).
 * <p>
 * An error that is none is worse than one that is missing. An application gives a script its
 * variables, and can add types, functions and operators; so in a script a name that is not known is
 * not an error, nor is anything that is made of it.
 */
public final class TypeErrors {

    /** The code of an error about a name that can be a type. */
    static final String UNKNOWN_TYPE = "unknown-type";

    private static final Logger logger = LoggerFactory.getLogger(TypeErrors.class);

    private static final Pattern SYMBOL = Pattern.compile("symbol:\\s*(?:static )?(\\w+)\\s+([\\w$]+)");
    private static final Pattern LOCATION = Pattern.compile("location:\\s*(?:variable \\S+ of type|class|interface|enum|record)\\s+(.+)");
    private static final Pattern PRIVATE = Pattern.compile("(\\S+) has \\w+ access in (\\S+)");

    private final String text;
    private final boolean script;
    private final int headLength;
    private final ProjectClasses project;
    private final Positions positions;

    private MarkedJava java;
    private MvelToJava translation;
    /** Statements in which something is not known, so that MVEL may have left the rest of it as it was. */
    private final Set<Integer> notUnderstood = new HashSet<>();
    private final Set<String> missingImports = new HashSet<>();
    private boolean packageMissing;
    private boolean aboutTheFlow;
    private boolean supertypeUnknown;
    private final List<Found> found = new ArrayList<>();
    private final List<int[]> unknownNameRanges = new ArrayList<>();

    private record Found(int start, int end, String message, String code, boolean aboutTheFlow) {
    }

    private TypeErrors(String text, ProjectClasses project) {
        this.text = text;
        this.project = project;
        this.script = new CaretContext(text, text.length()).documentKind() == DocumentKind.SCRIPT;
        this.headLength = script ? Mvel3CompletionHelper.SCRIPT_HEAD.length() : 0;
        this.positions = new Positions(text);
    }

    /** The errors in the order of the document; empty if it does not parse, or if there is no Java compiler. */
    public static List<Diagnostic> of(String text, ProjectClasses project) {
        return of(text, project, () -> true);
    }

    /**
     * @param wanted asked now and then; if it says no, the check stops and there are no errors
     */
    public static List<Diagnostic> of(String text, ProjectClasses project, BooleanSupplier wanted) {
        if (!isPossible() || !SyntaxErrors.of(text).isEmpty()) {
            return List.of();
        }
        try {
            return new TypeErrors(text, project).find(wanted);
        } catch (RuntimeException | StackOverflowError e) {
            // the compiler did not get through; what it would have said is not known
            logger.debug("The types are not checked", e);
            return List.of();
        }
    }

    /** Whether types can be checked with the Java that this runs on: a JDK can, a JRE cannot. */
    public static boolean isPossible() {
        return JavaCheck.isPossible();
    }

    private List<Diagnostic> find(BooleanSupplier wanted) {
        List<Problem> problems = SemanticAnalyzer.exclusively(() -> translate(wanted));
        while (problems == null && translation != null && wanted.getAsBoolean()) {
            // the Java compiler has the time it needs, while other questions can be answered
            problems = checked();
        }
        if (problems == null || !wanted.getAsBoolean()) {
            return List.of();
        }
        List<Problem> all = problems;
        SemanticAnalyzer.exclusively(() -> {
            explain(all);
            return null;
        });
        if (!found.isEmpty()) {
            removeWhatIsValidJava();
        }
        return found.stream()
                .sorted(Comparator.comparingInt(Found::start).thenComparingInt(Found::end))
                .map(this::asDiagnostic).toList();
    }

    private List<Problem> translate(BooleanSupplier wanted) {
        CaretContext end = new CaretContext(text, text.length());
        SemanticAnalyzer analyzer = new SemanticAnalyzer(project.typeSolver(), end.importedTypeNames());
        String unitText = script ? Mvel3CompletionHelper.asUnit(text) : text;
        Optional<CompilationUnit> unit = analyzer.treeForMvel(unitText);
        if (unit.isEmpty() && script) {
            // an expression that is the whole script has no semicolon
            unitText = Mvel3CompletionHelper.asUnit(text + "\n;");
            unit = analyzer.treeForMvel(unitText);
        }
        if (unit.isPresent()) {
            if (script) { // it can return anything
                unit.get().findFirst(MethodDeclaration.class).ifPresent(method -> method.setType("Object"));
            }
            MvelToJava rewriting = new MvelToJava(unit.get(), new Positions(unitText), project.typeSolver(), wanted);
            if (rewriting.rewrite()) {
                translation = rewriting;
                java = rewriting.print();
            }
        }
        return null;
    }

    /**
     * What the Java compiler finds, or null if it cannot read the Java. Then the statements that it
     * cannot read are left out: MVEL did not make Java of them.
     */
    private List<Problem> checked() {
        List<Problem> problems = JavaCheck.problemsOf(java.text(), project);
        Set<Integer> unreadable = new TreeSet<>();
        for (Problem problem : problems) {
            if (isAboutTheSyntax(problem.code())) {
                StatementPlace statement = java.statementAt(problem.position());
                if (statement == null || statement.statement() < 0) {
                    return List.of();
                }
                unreadable.add(statement.statement());
            }
        }
        if (unreadable.isEmpty()) {
            return problems;
        }
        unreadable.forEach(translation::leaveOut);
        java = SemanticAnalyzer.exclusively(translation::print);
        return null;
    }

    private static boolean isAboutTheSyntax(String code) {
        return code.startsWith("expected") || code.startsWith("illegal.start") || code.equals("illegal.char")
                || code.equals("premature.eof") || code.equals("not.stmt") || code.startsWith("restricted.type")
                || code.equals("orphaned") || code.equals("else.without.if");
    }

    /**
     * MVEL is an extension of Java: a statement that is valid Java is valid. If the Java that was made
     * of it is not, that is a defect of MVEL's compiler, and nothing that the document could do better.
     */
    private void removeWhatIsValidJava() {
        Set<Integer> notJava = new HashSet<>();
        List<int[]> leftOut = SemanticAnalyzer.exclusively(translation::leaveOutWhatOnlyMvelHas);
        MarkedJava plain;
        List<Problem> problems;
        boolean readable;
        do {
            plain = SemanticAnalyzer.exclusively(() -> translation.printOriginal(notJava));
            problems = JavaCheck.problemsOf(plain.text(), project);
            readable = true;
            for (Problem problem : problems) {
                if (isAboutTheSyntax(problem.code())) {
                    StatementPlace statement = plain.statementAt(problem.position());
                    if (statement == null || statement.statement() < 0 || !notJava.add(statement.statement()) && readable) {
                        return; // it is not even known where it stops being Java
                    }
                    plain.statementsNumbered(statement.statement())
                            .forEach(place -> leftOut.add(new int[] {place.start(), place.end()}));
                    readable = false;
                }
            }
        } while (!readable);

        Set<Integer> invalid = new HashSet<>();
        for (Problem problem : problems) {
            StatementPlace statement = plain.statementAt(problem.position());
            if (statement != null) {
                invalid.add(statement.start());
            }
        }
        // of a lambda that is passed to a method that only MVEL has, Java does not look at the statements
        List<LambdaPlace> notLookedAt = SemanticAnalyzer.exclusively(translation::lambdasWithABlock).stream()
                .filter(lambda -> invalid.contains(lambda.startOfStatement())).toList();
        MarkedJava java = plain;
        found.removeIf(error -> {
            if (notLookedAt.stream().anyMatch(lambda -> lambda.start() <= error.start() && error.end() <= lambda.end())) {
                return false;
            }
            if (leftOut.stream().anyMatch(place -> place[0] <= error.start() && error.end() <= place[1])) {
                return false; // only MVEL can say something about it
            }
            StatementPlace statement = java.statementAround(error.start(), error.end());
            return !error.aboutTheFlow() && statement != null && !invalid.contains(statement.start());
        });
    }

    // ---- what is found --------------------------------------------------------------------------

    private void explain(List<Problem> problems) {
        supertypeUnknown = translation.isASupertypeUnknown();
        // a type without an import can be one of the same package
        packageMissing = !project.isComplete() && translation.isInAPackage();
        for (Problem problem : problems) {
            if (isInAnImport(problem)) {
                missingImport(problem);
            } else if (isAboutAName(problem.code())) {
                StatementPlace statement = java.statementAt(problem.position());
                if (statement != null && !isAnAccessorNotUsed(problem)) {
                    notUnderstood.add(statement.statement());
                    unknownNameRanges.add(new int[]{problem.start(), problem.end()});
                }
            }
        }
        for (Problem problem : problems) {
            if (isInAnImport(problem)) {
                continue;
            }
            if (isAboutAName(problem.code())) {
                unknownName(problem);
            } else if (problem.code().equals("report.access")) {
                notAccessible(problem);
            } else if (JavaMessages.isUnderstood(problem.code()) && !JavaMessages.isAboutLargeNumbers(problem.code(), problem.message()) && !isAboutTheEndOfAScript(problem)
                    && (isFlowKnown() || !JavaMessages.isAboutTheFlow(problem.code()))) {
                other(problem);
            }
        }
        translation.refused().forEach(refused -> add(refused.start(), refused.end(), refused.message()));
        if (!script && !supertypeUnknown) {
            translation.unknownMethods().forEach((offset, name) ->
                    add(offset, offset + name.length(), "Cannot find the method '" + name + "'"));
        }
        List<int[]> values = translation.valuesOnTheirOwn();
        for (int i = 0; i < values.size(); i++) {
            int[] value = values.get(i);
            // in a script, the last one is its result, and an unknown thing can have properties
            boolean mayBeMeant = script && (i == values.size() - 1 || !text.substring(value[0] - headLength, value[1] - headLength).contains(" "));
            if (!mayBeMeant && found.stream().noneMatch(error -> error.start() < value[1] && value[0] < error.end())) {
                add(value[0], value[1], "Not a statement");
            }
        }
    }

    private static boolean isAboutAName(String code) {
        return code.startsWith("cant.resolve") || code.equals("doesnt.exist");
    }

    /** A script ends as it likes: with a value or without one. */
    private boolean isAboutTheEndOfAScript(Problem problem) {
        return script && (problem.code().equals("missing.ret.stmt") || problem.message().contains("missing return value"));
    }

    private boolean isFlowKnown() {
        return !translation.isAnythingLeftOut();
    }

    private boolean isInAnImport(Problem problem) {
        String generated = java.text();
        int lineStart = generated.lastIndexOf('\n', Math.max(0, problem.position() - 1)) + 1;
        return generated.startsWith("import ", lineStart);
    }

    private void missingImport(Problem problem) {
        int start = problem.start();
        int end = problem.end();
        if (start == end) {
            // of 'import com.acme.*' the compiler of Java 17 only says in which line it is
            start = java.text().lastIndexOf('\n', Math.max(0, problem.position() - 1)) + 1 + "import ".length();
            end = java.text().indexOf(".*", start);
        }
        List<Place> places = end < start ? List.of() : java.partsIn(start, end);
        if (places.isEmpty()) {
            return; // an import that is not written in the document
        }
        String name = java.textOf(start, end);
        int lineEnd = java.text().indexOf('\n', end);
        boolean onDemand = java.textOf(end, lineEnd).startsWith(".*");
        if (onDemand) {
            packageMissing = true;
        } else {
            missingImports.add(name.substring(name.lastIndexOf('.') + 1));
        }
        if (!project.isComplete()) {
            return; // it can be in a library that is not known
        }
        add(places, "Cannot find the " + (onDemand ? "package" : "type") + " '" + name + "'");
    }

    private void unknownName(Problem problem) {
        Place place = nameAt(problem);
        String scoped = java.textOf(problem.start(), problem.end());
        if (problem.code().equals("doesnt.exist")) {
            // of 'a.b.c' with an unknown 'a' Java says that there is no package 'a'
            List<Place> places = java.partsIn(problem.start(), problem.end());
            if (places.isEmpty()) {
                return;
            }
            String last = scoped.substring(scoped.lastIndexOf('.') + 1);
            if (!last.isEmpty() && Character.isUpperCase(last.charAt(0)) && scoped.contains(".")) {
                add(places, "Cannot find the type '" + scoped + "'");
            } else {
                unknown("variable", java.textOf(places.get(0).generatedStart(), places.get(0).generatedEnd()), places.get(0));
            }
            return;
        }

        Matcher symbol = SYMBOL.matcher(problem.message());
        if (!symbol.find()) {
            return;
        }
        String kind = symbol.group(1);
        String name = symbol.group(2);
        place = writtenAs(name, place, problem);
        if (place == null || translation.isFromTheApplication(place.start())) {
            return;
        }
        Matcher location = LOCATION.matcher(problem.message());
        boolean ofSomething = scoped.contains(".") && !kind.equals("class");
        if (!ofSomething || !location.find()) {
            if (kind.equals("class") && scoped.contains(".") && scoped.endsWith(name)) {
                add(java.partsIn(problem.start(), problem.end()), "Cannot find the type '" + scoped + "'");
            } else {
                unknown(kind, name, place);
            }
            return;
        }
        String type = location.group(1).strip();
        if (isAnAccessorNotUsed(problem)) {
            notAccessible(problem);
            return;
        }
        if (!areAllMembersKnown(type)) {
            return;
        }
        add(place.start(), place.end(), "'" + name + "' is not a " + (kind.equals("method") ? "method" : "member")
                + " of " + JavaMessages.shortened(type));
    }

    /** Whether every supertype of a type is found. If it is no type that can be looked up, nothing speaks against it. */
    private boolean areAllMembersKnown(String type) {
        try {
            SymbolReference<ResolvedReferenceTypeDeclaration> declaration = declarationOf(type);
            if (declaration.isSolved()) {
                declaration.getCorrespondingDeclaration().getAllAncestors();
            }
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private SymbolReference<ResolvedReferenceTypeDeclaration> declarationOf(String type) {
        return project.typeSolver().tryToSolveType(type.replaceAll("<.*", ""));
    }

    /** A name that stands by itself. */
    private void unknown(String kind, String name, Place place) {
        boolean type = kind.equals("class") || kind.equals("variable") && Character.isUpperCase(name.charAt(0));
        if (script || supertypeUnknown && !kind.equals("class") || translation.namesOfWhatIsLeftOut().contains(name)
                || type && (packageMissing || missingImports.contains(name))) {
            return;
        }
        add(place.start(), place.end(), switch (kind) {
            case "method" -> "Cannot find the method '" + name + "'";
            case "class" -> "Cannot find the type '" + name + "'";
            default -> "Cannot find '" + name + "'";
        }, type ? UNKNOWN_TYPE : null);
    }

    /** A field that cannot be reached. If it has an accessor, MVEL did not get to using that. */
    private void notAccessible(Problem problem) {
        StatementPlace statement = java.statementAt(problem.position());
        if (statement != null && notUnderstood.contains(statement.statement())) {
            return;
        }
        Place place = nameAt(problem);
        if (place == null) {
            return;
        }
        String message = isAnAccessorNotUsed(problem)
                ? "MVEL cannot use the accessor of '" + java.textOf(place.generatedStart(), place.generatedEnd()) + "' here: call it"
                : JavaMessages.of(problem.code(), problem.message());
        add(place.start(), place.end(), message);
    }

    /** Whether the member that Java does not find is a property, which MVEL reads and writes with a method. */
    private boolean isAnAccessorNotUsed(Problem problem) {
        String name;
        String type;
        Matcher symbol = SYMBOL.matcher(problem.message());
        Matcher location = LOCATION.matcher(problem.message());
        Matcher access = PRIVATE.matcher(problem.message());
        if (symbol.find() && location.find() && symbol.group(1).equals("variable")) {
            name = symbol.group(2);
            type = location.group(1).strip();
        } else if (access.find()) {
            name = access.group(1);
            type = access.group(2);
        } else {
            return false;
        }
        try {
            SymbolReference<ResolvedReferenceTypeDeclaration> declaration = declarationOf(type);
            return declaration.isSolved() && declaration.getCorrespondingDeclaration().getAllMethods().stream()
                    .map(method -> method.getDeclaration()).anyMatch(method -> isAccessorOf(name, method));
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean isAccessorOf(String property, ResolvedMethodDeclaration method) {
        String capitalized = Character.toUpperCase(property.charAt(0)) + property.substring(1);
        String name = method.getName();
        return method.getNumberOfParams() == 0
                ? name.equals(property) || name.equals("get" + capitalized) || name.equals("is" + capitalized)
                : method.getNumberOfParams() == 1 && name.equals("set" + capitalized);
    }

    private void other(Problem problem) {
        if (unknownNameRanges.stream().anyMatch(range -> problem.start() <= range[0] && range[1] <= problem.end())) {
            return;
        }
        aboutTheFlow = JavaMessages.isAboutTheFlow(problem.code());
        otherThanAName(problem);
        aboutTheFlow = false;
    }

    private void otherThanAName(Problem problem) {
        String message = JavaMessages.of(problem.code(), problem.message());
        boolean aboutOneName = problem.code().equals("already.defined") || problem.code().startsWith("var.might")
                || problem.code().equals("missing.ret.stmt")
                || problem.code().startsWith("cant.apply.symbol") && !java.textOf(problem.start(), problem.end()).startsWith("new ");
        Place name = aboutOneName ? nameAt(problem) : null;
        if (name != null) {
            add(name.start(), name.end(), message);
            return;
        }
        int end = problem.end();
        if (problem.code().startsWith("cant.apply.symbol") && aboutOneName) {
            message = "The types do not fit this operation"; // the method is one that MVEL chose
            end = java.endOfCall(end);
        }
        List<Place> places = java.partsIn(problem.start(), end);
        if (!places.isEmpty()) {
            if (problem.code().equals("operator.cant.be.applied")) {
                add(places.get(0).start() - 1, places.get(places.size() - 1).end(), message); // with the operator
            } else {
                add(places, message);
            }
            return;
        }
        StatementPlace statement = java.statementAt(problem.position());
        if (statement != null && statement.start() >= 0) {
            add(statement.start(), statement.end(), message);
        }
    }

    /** The name that a problem is about: the one at its position, or else the one that its range ends with. */
    private Place nameAt(Problem problem) {
        List<Place> places = java.partsIn(Math.min(problem.start(), problem.position()), Math.max(problem.end(), problem.position() + 1));
        for (Place place : places) {
            if (place.generatedStart() == problem.position() && place.generatedEnd() > place.generatedStart()) {
                return place;
            }
        }
        return places.stream().filter(place -> place.generatedEnd() == problem.end()).findFirst().orElse(null);
    }

    /**
     * Where the name itself is written. MVEL makes new nodes of some that have a name, and then only
     * something around the name is known.
     */
    private Place writtenAs(String name, Place place, Problem problem) {
        String document = translation.text();
        int start;
        int end;
        if (place != null) {
            start = place.start();
            end = place.end();
        } else {
            StatementPlace statement = java.statementAt(problem.position());
            if (statement == null || statement.start() < 0) {
                return null;
            }
            start = statement.start();
            end = statement.end();
        }
        Matcher word = Pattern.compile("(?<![\\w$])" + Pattern.quote(name) + "(?![\\w$])").matcher(document).region(start, end);
        word.useTransparentBounds(true);
        return word.find() ? new Place(problem.start(), problem.end(), word.start(), word.end()) : null;
    }

    private void add(List<Place> places, String message) {
        add(places.stream().mapToInt(Place::start).min().orElseThrow(),
                places.stream().mapToInt(Place::end).max().orElseThrow(), message);
    }

    private final Set<Integer> starts = new LinkedHashSet<>();

    private void add(int start, int end, String message) {
        add(start, end, message, null);
    }

    private void add(int start, int end, String message, String code) {
        int from = start - headLength;
        int to = Math.min(end - headLength, text.length());
        if (from < 0 || from >= to) {
            return; // not a part of the document
        }
        if (starts.add(from)) { // MVEL can use a part twice
            found.add(new Found(start, end, message, code, aboutTheFlow));
        }
    }

    private Diagnostic asDiagnostic(Found error) {
        Diagnostic diagnostic = new Diagnostic(
                positions.range(error.start() - headLength, Math.min(error.end() - headLength, text.length())), error.message());
        diagnostic.setSeverity(DiagnosticSeverity.Error);
        diagnostic.setSource(SyntaxErrors.SOURCE);
        if (error.code() != null) {
            diagnostic.setCode(error.code());
        }
        return diagnostic;
    }
}
