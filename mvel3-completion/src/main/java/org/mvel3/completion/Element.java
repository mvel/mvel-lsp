package org.mvel3.completion;

import com.github.javaparser.ast.Node;

/**
 * What a name in a document stands for.
 *
 * @param kind        what it is
 * @param name        the name of the variable, the member or the type; that of a method for a property
 * @param signature   the declaration in one line, for a reader: {@code String Person.getName()}
 * @param declaration the name in the document that declares it, or null if it is declared somewhere else
 * @param member      the type or the member that is declared somewhere else, or null
 */
record Element(Kind kind, String name, String signature, Node declaration, Member member) {

    enum Kind {
        VARIABLE, FIELD, METHOD, CONSTRUCTOR, TYPE
    }

    /** Whether another name stands for the same. */
    boolean isSameAs(Element other) {
        return declaration != null ? declaration == other.declaration : other.declaration == null && member != null && member.equals(other.member);
    }
}
