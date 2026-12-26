package org.mvel3.completion;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.SimpleName;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.resolution.declarations.ResolvedMethodDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedMethodLikeDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedValueDeclaration;
import com.github.javaparser.resolution.types.ResolvedReferenceType;
import com.github.javaparser.resolution.types.ResolvedType;
import org.antlr.v4.runtime.Token;
import org.eclipse.lsp4j.MarkupContent;
import org.eclipse.lsp4j.MarkupKind;
import org.eclipse.lsp4j.ParameterInformation;
import org.eclipse.lsp4j.SignatureHelp;
import org.eclipse.lsp4j.SignatureInformation;
import org.mvel3.parser.antlr4.Mvel3Lexer;

/** Finds the call whose arguments are being typed, and describes the methods that it can mean. */
final class Signatures {

    /** The order of overloads that differ in a primitive only: the most used first. */
    private static final List<String> PRIMITIVES = List.of("int", "long", "double", "boolean", "char", "float", "short", "byte");

    private final ProjectClasses project;

    Signatures(ProjectClasses project) {
        this.project = project;
    }

    SignatureHelp at(String document, int caretInDocument) {
        String text = document;
        int caretOffset = caretInDocument;
        int openQuote = openQuoteBefore(document, caretInDocument);
        if (openQuote >= 0) {
            // a string that is not closed yet: leave out what is there of it
            int lineEnd = document.indexOf('\n', caretInDocument);
            text = document.substring(0, openQuote) + (lineEnd < 0 ? "" : document.substring(lineEnd));
            caretOffset = openQuote;
        }
        CaretContext caret = new CaretContext(text, endOfString(text, caretOffset));
        if (caret.isInsideCommentOrString()) {
            return null;
        }
        SemanticAnalyzer analyzer = new SemanticAnalyzer(project.typeSolver(), caret.importedTypeNames());
        List<String> versions = new ArrayList<>();
        if (isEndOfValue(caret.previousTokenType()) && caret.nameStartOffset() == caret.caretOffset()) {
            // the caret is behind an argument, where no name can stand: f(1<caret>)
            versions.addAll(Mvel3CompletionHelper.versionsOf(text, caret, caret.caretOffset(), "+", caret.caretOffset()));
        } else {
            versions.addAll(Mvel3CompletionHelper.versionsOf(text, caret, caret.nameStartOffset(), "", caret.caretOffset()));
        }
        return analyzer.inFirstUnit(versions, unit -> unit.findFirst(SimpleName.class, name -> SemanticAnalyzer.isMarker(name.getIdentifier()))
                .flatMap(marker -> help(marker, new Elements(unit, analyzer, project)))).orElse(null);
    }

    /** In a string that is an argument, the call is the one around the string. */
    private static int endOfString(String text, int offset) {
        Positions positions = new Positions(text);
        for (Token token : new CaretContext(text, text.length()).tokenStream().getTokens()) {
            int start = token.getStartIndex() < 0 ? 0 : positions.offsetOfCodePoint(token.getStartIndex());
            if (start >= offset || token.getType() == Token.EOF) {
                break;
            }
            int end = positions.offsetOfCodePoint(token.getStopIndex() + 1);
            if (offset < end && (token.getType() == Mvel3Lexer.STRING_LITERAL || token.getType() == Mvel3Lexer.TEXT_BLOCK)) {
                return end;
            }
        }
        return offset;
    }

    /** A quote in the line of the caret that starts no string, because it is never closed; or -1. */
    private static int openQuoteBefore(String text, int offset) {
        Positions positions = new Positions(text);
        int end = 0; // of the last token
        int lineStart = text.lastIndexOf('\n', offset - 1) + 1;
        for (Token token : new CaretContext(text, text.length()).tokenStream().getTokens()) {
            int start = token.getType() == Token.EOF ? text.length() : positions.offsetOfCodePoint(token.getStartIndex());
            // the lexer makes no token of a quote that it cannot use
            int quote = text.substring(end, start).indexOf('"');
            if (quote >= 0 && end + quote >= lineStart) {
                return end + quote < offset ? end + quote : -1;
            }
            if (token.getType() == Token.EOF || start >= offset) {
                break;
            }
            end = positions.offsetOfCodePoint(token.getStopIndex() + 1);
        }
        return -1;
    }

    private static boolean isEndOfValue(int tokenType) {
        return switch (tokenType) {
            case Mvel3Lexer.RPAREN, Mvel3Lexer.RBRACK, Mvel3Lexer.STRING_LITERAL, Mvel3Lexer.TEXT_BLOCK, Mvel3Lexer.CHAR_LITERAL,
                    Mvel3Lexer.DECIMAL_LITERAL, Mvel3Lexer.FLOAT_LITERAL, Mvel3Lexer.BOOL_LITERAL, Mvel3Lexer.NULL_LITERAL,
                    Mvel3Lexer.BigDecimalLiteral, Mvel3Lexer.BigIntegerLiteral -> true;
            default -> false;
        };
    }

    private Optional<SignatureHelp> help(Node marker, Elements elements) {
        Node argument = marker;
        for (Node node = marker.getParentNode().orElse(null); node != null && !(node instanceof Statement); node = node.getParentNode().orElse(null)) {
            if (node instanceof MethodCallExpr call && SourceNames.offsetOf(call.getName()) != null && indexOf(call.getArguments(), argument) >= 0) {
                return help(elements.overloads(call), elements.ownerOf(call), call.getArguments(), indexOf(call.getArguments(), argument), elements);
            }
            if (node instanceof ObjectCreationExpr creation && indexOf(creation.getArguments(), argument) >= 0) {
                ResolvedType type = creation.getType().resolve();
                if (!type.isReferenceType()) {
                    return Optional.empty();
                }
                return help(type.asReferenceType().getTypeDeclaration().orElseThrow().getConstructors(), type.asReferenceType(),
                        creation.getArguments(), indexOf(creation.getArguments(), argument), elements);
            }
            argument = node;
        }
        return Optional.empty();
    }

    private static int indexOf(List<Expression> arguments, Node argument) {
        for (int i = 0; i < arguments.size(); i++) {
            if (arguments.get(i) == argument) {
                return i;
            }
        }
        return -1;
    }

    private Optional<SignatureHelp> help(List<? extends ResolvedMethodLikeDeclaration> overloads, ResolvedReferenceType owner,
                                         List<Expression> arguments, int index, Elements elements) {
        if (overloads.isEmpty()) {
            return Optional.empty();
        }
        List<ResolvedMethodLikeDeclaration> sorted = new ArrayList<>(overloads);
        sorted.sort(Comparator.comparing(ResolvedMethodLikeDeclaration::getNumberOfParams).thenComparing(Signatures::orderOf));

        int active = 0;
        int best = -1;
        List<SignatureInformation> signatures = new ArrayList<>();
        for (int i = 0; i < sorted.size(); i++) {
            ResolvedMethodLikeDeclaration method = sorted.get(i);
            signatures.add(describe(method, owner, elements));
            int fit = fit(method, owner, arguments, index);
            if (fit > best) {
                best = fit;
                active = i;
            }
        }
        ResolvedMethodLikeDeclaration method = sorted.get(active);
        boolean variadic = method.getNumberOfParams() > 0 && method.getLastParam().isVariadic();
        return Optional.of(new SignatureHelp(signatures, active, variadic ? Math.min(index, method.getNumberOfParams() - 1) : index));
    }

    private static String orderOf(ResolvedMethodLikeDeclaration method) {
        StringBuilder order = new StringBuilder();
        for (int i = 0; i < method.getNumberOfParams(); i++) {
            String type = typeOf(method, i).describe();
            int primitive = PRIMITIVES.indexOf(type);
            order.append(primitive >= 0 ? "!" + primitive : type).append(',');
        }
        return order.toString();
    }

    private static ResolvedType typeOf(ResolvedMethodLikeDeclaration method, int parameter) {
        return ((ResolvedValueDeclaration) method.getParam(parameter)).getType();
    }

    /** How well a method fits the arguments so far; -1 if it takes fewer. Arguments that are not known fit everything. */
    private static int fit(ResolvedMethodLikeDeclaration method, ResolvedReferenceType owner, List<Expression> arguments, int index) {
        int parameters = method.getNumberOfParams();
        boolean variadic = parameters > 0 && method.getLastParam().isVariadic();
        if (index >= parameters && !variadic) {
            return -1;
        }
        int fit = arguments.size() == parameters ? 1 : 0;
        for (int i = 0; i < arguments.size() && i < parameters; i++) {
            if (i == index) {
                continue; // it is being typed
            }
            try {
                ResolvedType expected = typeOf(method, i);
                ResolvedType wanted = owner == null ? expected : owner.useThisTypeParametersOnTheGivenType(expected);
                ResolvedType given = arguments.get(i).calculateResolvedType();
                fit += given.describe().equals(wanted.describe()) ? 4 : wanted.isAssignableBy(given) ? 2 : 0;
            } catch (RuntimeException e) {
                // not known
            }
        }
        return fit;
    }

    private SignatureInformation describe(ResolvedMethodLikeDeclaration method, ResolvedReferenceType owner, Elements elements) {
        List<String> parameters = elements.parameters(method, owner, null);
        String result = method instanceof ResolvedMethodDeclaration declared ? " : " + Elements.describe(owner, declared.getReturnType()) : "";
        SignatureInformation signature = new SignatureInformation(method.getName() + "(" + String.join(", ", parameters) + ")" + result);

        Member member = Member.of(method);
        Optional<String> comment = member == null ? Optional.empty() : new Documentation(project).commentOf(member);
        comment.map(JavadocMarkdown::of).filter(text -> !text.isEmpty()).ifPresent(text -> signature.setDocumentation(markdown(text)));
        signature.setParameters(parameters.stream().map(label -> {
            ParameterInformation parameter = new ParameterInformation(label);
            comment.map(text -> JavadocMarkdown.ofParameter(text, label.substring(label.lastIndexOf(' ') + 1)))
                    .ifPresent(text -> parameter.setDocumentation(markdown(text)));
            return parameter;
        }).toList());
        return signature;
    }

    private static MarkupContent markdown(String text) {
        return new MarkupContent(MarkupKind.MARKDOWN, text);
    }
}
