package org.mvel3.completion;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.TerminalNode;
import org.eclipse.lsp4j.DocumentSymbol;
import org.eclipse.lsp4j.SymbolKind;
import org.mvel3.completion.CaretContext.DocumentKind;
import org.mvel3.parser.antlr4.Mvel3Parser;

/**
 * Lists what a document declares: its types with their members, and the variables of the outer
 * statements of a script. It uses the parse tree, which knows where a declaration starts and ends,
 * and which is there for a document with errors as well.
 */
final class Outline {

    private final String text;
    private final Positions positions;

    private Outline(String text) {
        this.text = text;
        this.positions = new Positions(text);
    }

    static List<DocumentSymbol> of(String text) {
        CaretContext document = new CaretContext(text, 0);
        CommonTokenStream tokens = document.tokenStream();
        List<DocumentSymbol> symbols = new ArrayList<>();
        if (tokens.LA(1) == Token.EOF) {
            return symbols;
        }
        Mvel3Parser parser = new Mvel3Parser(tokens);
        parser.removeErrorListeners();
        ParserRuleContext tree = document.documentKind() == DocumentKind.UNIT ? parser.compilationunit() : parser.mvelStart();
        new Outline(text).collect(tree, null, symbols);
        return symbols;
    }

    /** @param whole the node around the declaration that has its modifiers, or null */
    private void collect(ParserRuleContext node, ParserRuleContext whole, List<DocumentSymbol> symbols) {
        ParserRuleContext range = whole == null ? node : whole;
        switch (node.getRuleIndex()) {
            case Mvel3Parser.RULE_block, Mvel3Parser.RULE_statement, Mvel3Parser.RULE_expression -> {
                // what is declared in there is of no interest from outside
            }
            case Mvel3Parser.RULE_typeDeclaration, Mvel3Parser.RULE_localTypeDeclaration,
                    Mvel3Parser.RULE_classBodyDeclaration, Mvel3Parser.RULE_interfaceBodyDeclaration -> collectChildren(node, node, symbols);
            case Mvel3Parser.RULE_classDeclaration -> addType(node, range, SymbolKind.Class, symbols);
            case Mvel3Parser.RULE_enumDeclaration -> addType(node, range, SymbolKind.Enum, symbols);
            case Mvel3Parser.RULE_interfaceDeclaration, Mvel3Parser.RULE_annotationTypeDeclaration ->
                    addType(node, range, SymbolKind.Interface, symbols);
            case Mvel3Parser.RULE_recordDeclaration -> addType(node, range, SymbolKind.Struct, symbols);
            case Mvel3Parser.RULE_enumConstant -> addType(node, node, SymbolKind.EnumMember, symbols);
            case Mvel3Parser.RULE_methodDeclaration, Mvel3Parser.RULE_interfaceCommonBodyDeclaration ->
                    add(name(node), SymbolKind.Method, parameters(node), textOf(child(node, Mvel3Parser.RULE_typeTypeOrVoid)), range, symbols);
            case Mvel3Parser.RULE_annotationMethodRest ->
                    add(name(node), SymbolKind.Method, "()", null, range, symbols);
            case Mvel3Parser.RULE_constructorDeclaration ->
                    add(name(node), SymbolKind.Constructor, parameters(node), null, range, symbols);
            case Mvel3Parser.RULE_compactConstructorDeclaration ->
                    add(name(node), SymbolKind.Constructor, "", null, range, symbols);
            case Mvel3Parser.RULE_recordComponent ->
                    add(name(node), SymbolKind.Field, "", textOf(child(node, Mvel3Parser.RULE_typeType)), node, symbols);
            case Mvel3Parser.RULE_fieldDeclaration -> addVariables(node, range, SymbolKind.Field, symbols);
            case Mvel3Parser.RULE_constDeclaration -> addVariables(node, range, SymbolKind.Constant, symbols);
            case Mvel3Parser.RULE_localVariableDeclaration -> addVariables(node, node, SymbolKind.Variable, symbols);
            default -> collectChildren(node, whole, symbols);
        }
    }

    private void collectChildren(ParserRuleContext node, ParserRuleContext whole, List<DocumentSymbol> symbols) {
        for (int i = 0; i < node.getChildCount(); i++) {
            if (node.getChild(i) instanceof ParserRuleContext child) {
                collect(child, whole, symbols);
            }
        }
    }

    private void addType(ParserRuleContext node, ParserRuleContext range, SymbolKind kind, List<DocumentSymbol> symbols) {
        DocumentSymbol type = add(name(node), kind, "", null, range, symbols);
        if (type != null) {
            collectChildren(node, null, type.getChildren());
        }
    }

    private void addVariables(ParserRuleContext node, ParserRuleContext range, SymbolKind kind, List<DocumentSymbol> symbols) {
        String type = textOf(child(node, Mvel3Parser.RULE_typeType));
        for (int i = 0; i < node.getChildCount(); i++) {
            ParseTree child = node.getChild(i);
            if (child instanceof ParserRuleContext variable) {
                switch (variable.getRuleIndex()) {
                    case Mvel3Parser.RULE_identifier -> add(variable, kind, "", type, range, symbols); // var a, var (a, b)
                    case Mvel3Parser.RULE_constantDeclarator -> add(name(variable), kind, "", type, range, symbols);
                    case Mvel3Parser.RULE_variableDeclarators -> children(variable, Mvel3Parser.RULE_variableDeclarator).forEach(declarator -> {
                        ParserRuleContext id = child(declarator, Mvel3Parser.RULE_variableDeclaratorId);
                        add(id == null ? null : name(id), kind, "", type, range, symbols);
                    });
                    default -> {
                    }
                }
            }
        }
    }

    private DocumentSymbol add(ParserRuleContext name, SymbolKind kind, String suffix, String detail,
                               ParserRuleContext whole, List<DocumentSymbol> symbols) {
        if (name == null || !isWritten(name) || !isWritten(whole)) {
            return null; // the user has not come that far
        }
        DocumentSymbol symbol = new DocumentSymbol(textOf(name) + suffix, kind,
                positions.range(startOf(whole), Math.max(endOf(whole), endOf(name))), positions.range(startOf(name), endOf(name)));
        symbol.setDetail(detail);
        symbol.setChildren(new ArrayList<>());
        symbols.add(symbol);
        return symbol;
    }

    private String parameters(ParserRuleContext method) {
        List<String> types = new ArrayList<>();
        collectParameters(child(method, Mvel3Parser.RULE_formalParameters), types);
        return "(" + String.join(", ", types) + ")";
    }

    private void collectParameters(ParserRuleContext node, List<String> types) {
        if (node == null) {
            return;
        }
        for (ParserRuleContext child : children(node, -1)) {
            if (child.getRuleIndex() == Mvel3Parser.RULE_formalParameter) {
                String type = textOf(child(child, Mvel3Parser.RULE_typeType));
                if (type != null) {
                    boolean varArgs = IntStream.range(0, child.getChildCount()).mapToObj(child::getChild)
                            .anyMatch(part -> part instanceof TerminalNode leaf && leaf.getSymbol().getType() == Mvel3Parser.ELLIPSIS);
                    types.add(varArgs ? type + "..." : type);
                }
            } else {
                collectParameters(child, types);
            }
        }
    }

    // ---- the parse tree -------------------------------------------------------------------------

    private static ParserRuleContext name(ParserRuleContext node) {
        return child(node, Mvel3Parser.RULE_identifier);
    }

    private static ParserRuleContext child(ParserRuleContext node, int rule) {
        List<ParserRuleContext> children = children(node, rule);
        return children.isEmpty() ? null : children.get(0);
    }

    /** The children that a rule made; all if the rule is -1. */
    private static List<ParserRuleContext> children(ParserRuleContext node, int rule) {
        List<ParserRuleContext> children = new ArrayList<>();
        for (int i = 0; i < node.getChildCount(); i++) {
            if (node.getChild(i) instanceof ParserRuleContext child && (rule < 0 || child.getRuleIndex() == rule)) {
                children.add(child);
            }
        }
        return children;
    }

    /** Whether there is text for a node: the parser makes up tokens that are missing. */
    private static boolean isWritten(ParserRuleContext node) {
        return node.getStart() != null && node.getStop() != null
                && node.getStart().getStartIndex() >= 0 && node.getStart().getType() != Token.EOF
                && node.getStop().getStopIndex() >= node.getStart().getStartIndex()
                // a name in which there is an error is some other word
                && (node.exception == null || node.getRuleIndex() != Mvel3Parser.RULE_identifier);
    }

    private int startOf(ParserRuleContext node) {
        return positions.offsetOfCodePoint(node.getStart().getStartIndex());
    }

    private int endOf(ParserRuleContext node) {
        return Math.min(text.length(), positions.offsetOfCodePoint(node.getStop().getStopIndex() + 1));
    }

    private String textOf(ParserRuleContext node) {
        return node == null || !isWritten(node) ? null : text.substring(startOf(node), endOf(node)).replaceAll("\\s+", " ");
    }
}
