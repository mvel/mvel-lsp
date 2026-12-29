package org.mvel3.lsp.server;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.eclipse.lsp4j.Location;
import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.Range;
import org.mvel3.parser.antlr4.Mvel3Lexer;
import org.mvel3.parser.antlr4.Mvel3Parser;
import org.mvel3.parser.antlr4.Mvel3ToJavaParserVisitor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public class MvelWorkspaceIndex {

    private static final Logger logger = LoggerFactory.getLogger(MvelWorkspaceIndex.class);

    private final Map<String, MvelFileIndex> files = new ConcurrentHashMap<>();
    private final Map<String, FileDeclaration> declarations = new ConcurrentHashMap<>();
    private final Map<String, String> openDocuments = new ConcurrentHashMap<>();
    private final MvelWorkspaceTypeSolver typeSolver = new MvelWorkspaceTypeSolver();
    private List<Path> workspaceFolders = List.of();

    public void scan(List<Path> folders) {
        this.workspaceFolders = List.copyOf(folders);
        files.clear();
        declarations.clear();
        typeSolver.clear();
        for (Path folder : folders) {
            scanFolder(folder);
        }
    }

    public void fileChanged(String uri) {
        Path path = Projects.toPath(uri);
        if (path == null || !path.toString().endsWith(".mvel")) {
            return;
        }
        removeFile(uri);
        String text = openDocuments.get(uri);
        if (text == null) {
            try {
                text = Files.readString(path);
            } catch (IOException e) {
                logger.debug("Cannot read {}", path, e);
                return;
            }
        }
        indexFile(uri, text);
    }

    public void fileOpened(String uri, String text) {
        openDocuments.put(uri, text);
        removeFile(uri);
        indexFile(uri, text);
    }

    public void fileClosed(String uri) {
        openDocuments.remove(uri);
        fileChanged(uri);
    }

    public Optional<FileDeclaration> declaration(String fqn) {
        return Optional.ofNullable(declarations.get(fqn));
    }

    public List<MvelFileIndex> filesImporting(String fqn) {
        String packageName = fqn.contains(".") ? fqn.substring(0, fqn.lastIndexOf('.')) : "";
        String wildcardImport = packageName.isEmpty() ? null : packageName + ".*";
        return files.values().stream()
                .filter(file -> file.imports().contains(fqn)
                        || (wildcardImport != null && file.imports().contains(wildcardImport)))
                .toList();
    }

    public List<Location> referencesOf(String fqn) {
        String simpleName = fqn.contains(".") ? fqn.substring(fqn.lastIndexOf('.') + 1) : fqn;
        List<Location> locations = new ArrayList<>();
        for (MvelFileIndex file : files.values()) {
            boolean importsIt = file.imports().contains(fqn);
            if (!importsIt) {
                String pkg = fqn.contains(".") ? fqn.substring(0, fqn.lastIndexOf('.')) : "";
                importsIt = file.imports().contains(pkg + ".*") || pkg.equals(file.packageName());
            }
            if (!importsIt) continue;
            String text = textOf(file.uri());
            if (text == null) continue;
            String[] lines = text.split("\n", -1);
            for (int line = 0; line < lines.length; line++) {
                int col = 0;
                while ((col = lines[line].indexOf(simpleName, col)) >= 0) {
                    int end = col + simpleName.length();
                    boolean wordStart = col == 0 || !Character.isJavaIdentifierPart(lines[line].charAt(col - 1));
                    boolean wordEnd = end >= lines[line].length() || !Character.isJavaIdentifierPart(lines[line].charAt(end));
                    if (wordStart && wordEnd) {
                        locations.add(new Location(file.uri(),
                                new Range(new Position(line, col), new Position(line, end))));
                    }
                    col = end;
                }
            }
        }
        return locations;
    }

    private String textOf(String uri) {
        String text = openDocuments.get(uri);
        if (text != null) return text;
        Path path = Projects.toPath(uri);
        if (path == null) return null;
        try {
            return Files.isRegularFile(path) ? Files.readString(path) : null;
        } catch (IOException e) {
            return null;
        }
    }

    public MvelWorkspaceTypeSolver typeSolver() {
        return typeSolver;
    }

    public Map<String, MvelFileIndex> files() {
        return files;
    }

    // ---- internals ------------------------------------------------------------------------------

    private void scanFolder(Path folder) {
        if (!Files.isDirectory(folder)) {
            return;
        }
        try {
            Files.walkFileTree(folder, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (file.toString().endsWith(".mvel")) {
                        try {
                            String uri = file.toUri().toString();
                            String text = openDocuments.getOrDefault(uri, Files.readString(file));
                            indexFile(uri, text);
                        } catch (IOException e) {
                            logger.debug("Cannot read {}", file, e);
                        }
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            logger.warn("Cannot scan {}", folder, e);
        }
    }

    private void indexFile(String uri, String text) {
        Mvel3Lexer lexer = new Mvel3Lexer(CharStreams.fromString(text));
        CommonTokenStream tokens = new CommonTokenStream(lexer);
        Mvel3Parser parser = new Mvel3Parser(tokens);
        Mvel3Parser.CompilationunitContext ctx = parser.compilationunit();

        List<String> imports = new ArrayList<>();
        for (Mvel3Parser.ImportDeclarationContext importCtx : ctx.importDeclaration()) {
            String name = importCtx.qualifiedName().getText();
            boolean asterisk = importCtx.getChildCount() > 3
                    && "*".equals(importCtx.getChild(importCtx.getChildCount() - 2).getText());
            imports.add(asterisk ? name + ".*" : name);
        }

        Node node = new Mvel3ToJavaParserVisitor(false).visit(ctx);
        if (!(node instanceof CompilationUnit ast)) {
            return;
        }
        ast.getTypes().forEach(type -> type.setParentNode(ast));

        String packageName = ast.getPackageDeclaration()
                .map(pd -> pd.getNameAsString())
                .orElse("");

        List<FileDeclaration> fileDeclarations = new ArrayList<>();

        for (TypeDeclaration<?> type : ast.getTypes()) {
            String fqn = packageName.isEmpty() ? type.getNameAsString()
                    : packageName + "." + type.getNameAsString();
            Range range = rangeOf(type);
            FileDeclaration decl = new FileDeclaration(FileDeclaration.Kind.TYPE,
                    type.getNameAsString(), fqn, uri, range);
            fileDeclarations.add(decl);
            declarations.put(fqn, decl);
            typeSolver.register(fqn, type);
        }

        for (TypeDeclaration<?> type : ast.getTypes()) {
            for (BodyDeclaration<?> member : type.getMembers()) {
                if (member instanceof MethodDeclaration method) {
                    String typeFqn = packageName.isEmpty() ? type.getNameAsString()
                            : packageName + "." + type.getNameAsString();
                    String fqn = typeFqn + "." + method.getNameAsString();
                    Range range = rangeOf(method);
                    FileDeclaration decl = new FileDeclaration(FileDeclaration.Kind.FUNCTION,
                            method.getNameAsString(), fqn, uri, range);
                    fileDeclarations.add(decl);
                    declarations.put(fqn, decl);
                }
            }
        }

        for (TypeDeclaration<?> type : ast.getTypes()) {
            for (BodyDeclaration<?> member : type.getMembers()) {
                if (member instanceof FieldDeclaration field) {
                    String typeFqn = packageName.isEmpty() ? type.getNameAsString()
                            : packageName + "." + type.getNameAsString();
                    for (VariableDeclarator var : field.getVariables()) {
                        String fqn = typeFqn + "." + var.getNameAsString();
                        Range range = rangeOf(var);
                        FileDeclaration decl = new FileDeclaration(FileDeclaration.Kind.VARIABLE,
                                var.getNameAsString(), fqn, uri, range);
                        fileDeclarations.add(decl);
                        declarations.put(fqn, decl);
                    }
                }
            }
        }

        MvelFileIndex fileIndex = new MvelFileIndex(uri, packageName, List.copyOf(fileDeclarations),
                imports, ast);
        files.put(uri, fileIndex);
    }

    private void removeFile(String uri) {
        MvelFileIndex existing = files.remove(uri);
        if (existing != null) {
            for (FileDeclaration decl : existing.declarations()) {
                declarations.remove(decl.fqn());
                if (decl.kind() == FileDeclaration.Kind.TYPE) {
                    typeSolver.remove(decl.fqn());
                }
            }
        }
    }

    private static Range rangeOf(Node node) {
        return node.getRange()
                .map(r -> new Range(
                        new Position(r.begin.line - 1, r.begin.column - 1),
                        new Position(r.end.line - 1, r.end.column)))
                .orElse(new Range(new Position(0, 0), new Position(0, 0)));
    }
}
