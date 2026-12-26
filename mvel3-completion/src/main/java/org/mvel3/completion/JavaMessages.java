package org.mvel3.completion;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Says what the Java compiler found in the words of someone who wrote MVEL. */
final class JavaMessages {

    private static final Pattern PACKAGE = Pattern.compile("\\b(?:[a-z_][\\w$]*\\.)+(?=[A-Z])");
    private static final Pattern GIVEN_TYPES = Pattern.compile(
            "(?:method|constructor) (\\S+) in .*?required:\\s*(.*?)\\s*found:\\s*(.*?)\\s*reason:.*", Pattern.DOTALL);
    private static final Pattern TWO_OPERANDS = Pattern.compile(
            "bad operand types for binary operator '(.+?)'\\s*first type:\\s*(.+?)\\s*second type:\\s*(.+?)(?:\\s*where .*)?", Pattern.DOTALL);
    private static final Pattern ONE_OPERAND = Pattern.compile("bad operand type (.+) for unary operator '(.+?)'.*", Pattern.DOTALL);
    private static final Pattern FOR_EACH = Pattern.compile(".*found:\\s*(.+?)\\s*", Pattern.DOTALL);
    private static final Pattern VARIABLE = Pattern.compile("variable (\\S+) (?:is already defined|might).*", Pattern.DOTALL);

    /** What can be said without knowing the Java that was generated. Everything else is not reported. */
    private static final Set<String> UNDERSTOOD = Set.of(
            "prob.found.req", "cant.apply.symbol", "cant.apply.symbols", "cant.apply.diamond.1",
            "operator.cant.be.applied", "operator.cant.be.applied.1", "foreach.not.applicable.to.type",
            "incomparable.types", "cant.deref", "array.req.but.found", "illegal.initializer.for.type",
            "already.defined", "unexpected.type", "cant.assign.val.to.var", "cant.infer.local.var.type",
            "abstract.cant.be.instantiated", "does.not.override.abstract", "non-static.cant.be.ref",
            "not.def.public.cant.access", "break.outside.switch.loop", "cont.outside.loop", "undef.label",
            "void.not.allowed.here", "illegal.start.of.type", "not.within.bounds", "wrong.number.type.args",
            "cant.inherit.from.final", "duplicate.default.label", "duplicate.case.label", "not.exhaustive");

    /** These are about the way through a method, so they need all of its statements. */
    private static final Set<String> ABOUT_THE_FLOW = Set.of(
            "missing.ret.stmt", "var.might.not.have.been.initialized", "var.might.already.be.assigned",
            "unreachable.stmt", "unreported.exception.need.to.catch.or.throw", "except.never.thrown.in.try",
            "initializer.must.be.able.to.complete.normally");

    private JavaMessages() {
    }

    static boolean isAboutTheFlow(String code) {
        return ABOUT_THE_FLOW.contains(code);
    }

    static boolean isUnderstood(String code) {
        return UNDERSTOOD.contains(code) || ABOUT_THE_FLOW.contains(code);
    }

    /**
     * MVEL calculates with {@code BigDecimal} and {@code BigInteger} and any other number, but its
     * compiler leaves some of the operators of a longer calculation as they are.
     */
    static boolean isAboutLargeNumbers(String code, String message) {
        Matcher operands = TWO_OPERANDS.matcher(message);
        return code.equals("operator.cant.be.applied.1") && operands.matches()
                && isNumber(operands.group(2)) && isNumber(operands.group(3))
                && (operands.group(2) + operands.group(3)).contains("java.math.Big");
    }

    private static boolean isNumber(String type) {
        return type.matches("int|long|short|byte|char|float|double|java\\.math\\.Big(Decimal|Integer)"
                + "|java\\.lang\\.(Integer|Long|Short|Byte|Character|Float|Double)");
    }

    static String of(String code, String message) {
        return switch (code) {
            case "prob.found.req" -> sentence(incompatible(message));
            case "cant.apply.symbol" -> wrongArguments(message);
            case "cant.apply.symbols" -> sentence(firstLine(message));
            case "operator.cant.be.applied.1" -> {
                Matcher operands = TWO_OPERANDS.matcher(message);
                yield operands.matches()
                        ? "'" + operands.group(1) + "' cannot be applied to " + shortened(operands.group(2)) + " and " + shortened(operands.group(3))
                        : sentence(firstLine(message));
            }
            case "operator.cant.be.applied" -> {
                Matcher operand = ONE_OPERAND.matcher(message);
                yield operand.matches()
                        ? "'" + operand.group(2) + "' cannot be applied to " + shortened(operand.group(1))
                        : sentence(firstLine(message));
            }
            case "foreach.not.applicable.to.type" -> {
                Matcher found = FOR_EACH.matcher(message);
                yield "for-each needs an array or an Iterable" + (found.matches() ? ", not " + shortened(found.group(1)) : "");
            }
            // MVEL makes 'a != null ? a.b : null.c' of 'a?.b.c'
            case "cant.deref" -> message.contains("<nulltype>") || message.contains("<null>")
                    ? "What is before this can be null: use '?.' here too"
                    : sentence(firstLine(message));
            case "already.defined" -> named(message, " is already defined");
            case "var.might.not.have.been.initialized" -> named(message, " might not have been initialized");
            case "unexpected.type" -> "A variable is needed here, not a value";
            default -> sentence(message.strip().replaceAll("\\s+", " "));
        };
    }

    private static String named(String message, String what) {
        Matcher variable = VARIABLE.matcher(message);
        return variable.matches() ? "'" + variable.group(1) + "'" + what : sentence(firstLine(message));
    }

    /** {@code incompatible types: bad return type in lambda expression} has the reason in the next line. */
    private static String incompatible(String message) {
        String[] lines = message.replaceFirst("^incompatible types: ", "").split("\\R");
        return lines.length > 1 && lines[0].startsWith("bad ") ? lines[1].strip() : lines[0].strip();
    }

    private static String wrongArguments(String message) {
        Matcher types = GIVEN_TYPES.matcher(message);
        if (!types.matches()) {
            return sentence(firstLine(message));
        }
        return types.group(1) + arguments(types.group(2)) + " cannot be applied to " + arguments(types.group(3));
    }

    private static String arguments(String types) {
        return "(" + (types.equals("no arguments") ? "" : shortened(types)) + ")";
    }

    private static String firstLine(String message) {
        return message.strip().lines().findFirst().orElse("").strip();
    }

    /** Types without their packages. */
    static String shortened(String message) {
        return PACKAGE.matcher(message).replaceAll("");
    }

    private static String sentence(String message) {
        String shortened = shortened(message);
        int end = 0;
        while (end < shortened.length() && Character.isLetter(shortened.charAt(end))) {
            end++;
        }
        boolean typeName = Set.of("int", "long", "short", "byte", "char", "float", "double", "boolean", "void")
                .contains(shortened.substring(0, end));
        return typeName || end == 0 ? shortened : shortened.substring(0, 1).toUpperCase(Locale.ENGLISH) + shortened.substring(1);
    }
}
