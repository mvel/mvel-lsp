package org.mvel3.completion;

import java.util.List;

import org.mvel3.operator.InfixOperator;
import org.mvel3.operator.Left;
import org.mvel3.operator.OperatorRegistry;
import org.mvel3.operator.Right;

/**
 * The named infix operators that MVEL's grammar defines, with the types of their results.
 * <p>
 * What an operator does is registered by the application that runs a document. To check the types
 * around one it is enough to know what it gives, so these take anything and are never run. They
 * are public because generated code names them.
 */
public final class KnownOperators {

    private static final List<Class<?>> ALL = List.of(In.class, Contains.class, Matches.class, SoundsLike.class, StrSim.class);

    private KnownOperators() {
    }

    static OperatorRegistry registry() {
        OperatorRegistry registry = new OperatorRegistry();
        ALL.forEach(registry::register);
        return registry;
    }

    static List<String> classNames() {
        return ALL.stream().map(Class::getCanonicalName).toList();
    }

    @InfixOperator("in")
    public static final class In {
        public static boolean in(@Left Object left, @Right Object right) {
            throw new UnsupportedOperationException();
        }
    }

    @InfixOperator("contains")
    public static final class Contains {
        public static boolean contains(@Left Object left, @Right Object right) {
            throw new UnsupportedOperationException();
        }
    }

    @InfixOperator("matches")
    public static final class Matches {
        public static boolean matches(@Left Object left, @Right Object right) {
            throw new UnsupportedOperationException();
        }
    }

    @InfixOperator("soundslike")
    public static final class SoundsLike {
        public static boolean soundslike(@Left Object left, @Right Object right) {
            throw new UnsupportedOperationException();
        }
    }

    @InfixOperator("strsim")
    public static final class StrSim {
        public static float strsim(@Left Object left, @Right Object right) {
            throw new UnsupportedOperationException();
        }
    }
}
