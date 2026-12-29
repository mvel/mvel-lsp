package org.mvel3.lsp.server;

import org.eclipse.lsp4j.Range;

public record FileDeclaration(Kind kind, String name, String fqn, String uri, Range range) {

    public enum Kind { TYPE, FUNCTION, VARIABLE }
}
