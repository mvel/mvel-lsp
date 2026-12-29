package org.mvel3.lsp.server;

import com.github.javaparser.ast.CompilationUnit;

import java.util.List;

public record MvelFileIndex(String uri, String packageName,
                            List<FileDeclaration> declarations,
                            List<String> imports,
                            CompilationUnit ast) {
}
