package org.mvel3.completion;

import com.vmware.antlr4c3.CodeCompletionCore;
import com.vmware.antlr4c3.CodeCompletionCore.CandidatesCollection;
import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CommonToken;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.ListTokenSource;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ParseTree;
import org.mvel3.completion.CaretContext.DocumentKind;
import org.mvel3.parser.antlr4.Mvel3Lexer;
import org.mvel3.parser.antlr4.Mvel3Parser;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * What the grammar allows at the caret: tokens, and the rules that stand for names and types.
 * <p>
 * The candidates come from antlr4-c3, which walks the grammar along the tokens before the
 * caret. Its cost grows with the square of the number of tokens it walks, so a long document
 * is not walked from its start: the walk starts at the block or the class body that the
 * caret is in, and the statements or members of it that are complete before the caret are
 * left out, all but the last. What can follow does not depend on them. The last one stays
 * because it may go on: an {@code if} with an {@code else}, a {@code try} with a
 * {@code catch}.
 * <p>
 * Where the walk can start is read from a parse of the document. If the document has a
 * syntax error before that place, the parse is not relied on and the whole document is walked.
 */
final class GrammarCandidates {

    /**
     * Rules that the walk reports as a whole instead of listing their tokens. Without them every
     * word that can also be a name ({@code module}, {@code in}, {@code step}) would be offered
     * wherever a name can stand.
     */
    private static final Set<Integer> PREFERRED_RULES = Set.of(
            Mvel3Parser.RULE_typeIdentifier,
            Mvel3Parser.RULE_identifier,
            Mvel3Parser.RULE_infixIdentifier);

    private final CaretContext caret;

    GrammarCandidates(CaretContext caret) {
        this.caret = caret;
    }

    /** The candidates for every way the document can be read: as a compilation unit, as a script, or both. */
    List<CandidatesCollection> collect() {
        List<CandidatesCollection> candidates = new ArrayList<>();
        if (caret.documentKind() == DocumentKind.UNIT) {
            candidates.add(collect(Mvel3Parser.RULE_compilationunit));
        } else {
            candidates.add(collect(Mvel3Parser.RULE_mvelStart));
            if (caret.isAtStartOfDocument()) {
                // the first word of a document can still be 'package' or 'class'
                candidates.add(collect(Mvel3Parser.RULE_compilationunit));
            }
        }
        return candidates;
    }

    private CandidatesCollection collect(int startRule) {
        Walk walk = shortWalk(startRule);
        if (walk == null) {
            CommonTokenStream tokens = caret.tokenStream();
            walk = new Walk(tokens, context(startRule, tokens.get(0)), caret.caretTokenIndex());
        }
        Mvel3Parser parser = new Mvel3Parser(walk.tokens());
        parser.removeErrorListeners();
        CodeCompletionCore core = new CodeCompletionCore(parser, PREFERRED_RULES, Tokens.IGNORED);
        return core.collectCandidates(walk.caretTokenIndex(), walk.startContext());
    }

    /** The tokens to walk, the rule to walk them with, and where in them the caret is. */
    private record Walk(CommonTokenStream tokens, ParserRuleContext startContext, int caretTokenIndex) {
    }

    /** The walk asks a context only for its rule and for the token it starts at. */
    private static ParserRuleContext context(int rule, Token start) {
        ParserRuleContext context = switch (rule) {
            case Mvel3Parser.RULE_compilationunit -> new Mvel3Parser.CompilationunitContext(null, -1);
            case Mvel3Parser.RULE_mvelStart -> new Mvel3Parser.MvelStartContext(null, -1);
            case Mvel3Parser.RULE_block -> new Mvel3Parser.BlockContext(null, -1);
            case Mvel3Parser.RULE_classBody -> new Mvel3Parser.ClassBodyContext(null, -1);
            default -> throw new IllegalArgumentException("No start context for rule " + rule);
        };
        context.start = start;
        return context;
    }

    // ---- a shorter walk ---------------------------------------------------------------------------

    private Walk shortWalk(int startRule) {
        int         caretIndex = caret.caretTokenIndex();
        Mvel3Parser parser     = new Mvel3Parser(caret.tokenStream());
        parser.removeErrorListeners();
        int[] firstError = {Integer.MAX_VALUE};
        parser.addErrorListener(new BaseErrorListener() {
            @Override
            public void syntaxError(Recognizer<?, ?> recognizer, Object offendingSymbol, int line, int column,
                                    String message, RecognitionException e) {
                if (offendingSymbol instanceof Token token) {
                    firstError[0] = Math.min(firstError[0], token.getTokenIndex());
                }
            }
        });
        ParserRuleContext root;
        try {
            root = startRule == Mvel3Parser.RULE_mvelStart ? parser.mvelStart() : parser.compilationunit();
        } catch (RuntimeException e) {
            return null;
        }

        ParserRuleContext container = innermostContainer(root, caretIndex, firstError[0]);
        if (container == null) {
            return null;
        }

        // the parts of the container that are complete before the caret; all but the last can go
        int               keepFrom     = -1;
        ParserRuleContext lastComplete = null;
        for (ParseTree child : container.children) {
            if (isPart(container, child) && child instanceof ParserRuleContext part) {
                boolean complete = part.stop != null && part.stop.getTokenIndex() < caretIndex
                                   && part.stop.getTokenIndex() < firstError[0];
                if (!complete) {
                    break;
                }
                lastComplete = part;
            }
        }
        if (lastComplete != null) {
            keepFrom = containsPredicatedExpression(lastComplete)
                       ? lastComplete.stop.getTokenIndex() + 1
                       : lastComplete.start.getTokenIndex();
        }

        List<Token> all    = caret.tokenStream().getTokens();
        List<Token> kept   = new ArrayList<>();
        boolean     braced = !(container instanceof Mvel3Parser.MvelStartContext);
        int         from   = braced ? container.start.getTokenIndex() + 1 : container.start.getTokenIndex();
        if (braced) {
            kept.add(new CommonToken(container.start));
        }
        if (keepFrom > from) {
            from = keepFrom;
        }
        for (int i = from; i <= caretIndex; i++) {
            kept.add(new CommonToken(all.get(i)));
        }
        int keptCaretIndex = kept.size() - 1;
        if (kept.get(keptCaretIndex).getType() != Token.EOF) {
            kept.add(new CommonToken(Token.EOF, "<EOF>"));
        }
        CommonTokenStream tokens = new CommonTokenStream(new ListTokenSource(kept));
        tokens.fill();
        return new Walk(tokens, context(container.getRuleIndex(), tokens.get(0)), keptCaretIndex);
    }

    private static boolean containsPredicatedExpression(ParserRuleContext context) {
        if (context.start != null && context.start.getType() == Mvel3Lexer.MATCH_KW) {
            return true;
        }
        if (context.children != null) {
            for (ParseTree child : context.children) {
                if (child instanceof ParserRuleContext childContext && containsPredicatedExpression(childContext)) {
                    return true;
                }
            }
        }
        return false;
    }


    /**
     * The innermost block or class body that the caret is in, or the script as a whole. A block
     * or a body counts only if its brace is still open at the caret, and if nothing before it
     * failed to parse.
     */
    private ParserRuleContext innermostContainer(ParserRuleContext context, int caretIndex, int firstError) {
        if (context.start == null || context.start.getTokenIndex() >= caretIndex
                || context.start.getTokenIndex() >= firstError) {
            return null;
        }
        ParserRuleContext innermost = null;
        if (context instanceof Mvel3Parser.MvelStartContext script) {
            innermost = script.blockStatement().isEmpty() ? null : script;
        } else if ((context instanceof Mvel3Parser.BlockContext || context instanceof Mvel3Parser.ClassBodyContext)
                && caret.isOpenAtCaret(context.start.getTokenIndex())) {
            innermost = context;
        }
        if (context.children != null) {
            for (ParseTree child : context.children) {
                if (child instanceof ParserRuleContext childContext) {
                    ParserRuleContext inner = innermostContainer(childContext, caretIndex, firstError);
                    if (inner != null) {
                        innermost = inner;
                    }
                }
            }
        }
        return innermost;
    }

    /** Whether a child is one of the parts that its container repeats: a statement, a member. */
    private static boolean isPart(ParserRuleContext container, ParseTree child) {
        return container instanceof Mvel3Parser.ClassBodyContext
                ? child instanceof Mvel3Parser.ClassBodyDeclarationContext
                : child instanceof Mvel3Parser.BlockStatementContext;
    }
}
