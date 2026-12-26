package io.github.graphmaquina.codegen.source;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ImportTree;
import io.github.graphmaquina.codegen.model.SourceLocation;
import io.github.graphmaquina.codegen.name.ModuleName;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SpelledName;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import lombok.NonNull;

/**
 * One original compilation unit that was parsed but never attributed, together with the origin of its file.
 * The tree exposes declarations, modifiers, types and annotations; nothing here evaluates a body.
 */
public record SourceUnit(@NonNull CompilationUnitTree tree, @NonNull SourceLocation origin) {

    /** {@code ImportTree.isModule()}, empty on a javac below Java 23, which has no module imports. */
    private static final Optional<Method> IS_MODULE = isModuleMethod();
    /** What an import on demand spells in place of the name of a type. */
    private static final SimpleName ON_DEMAND = new SimpleName("*");

    public SourceUnit {
    }

    /** What the names this unit spells resolve against: its package and its imports. */
    TypeHeader.Scope scope() {
        List<SpelledName> singleImports = new ArrayList<>();
        List<SpelledName> onDemandImports = new ArrayList<>();
        List<ModuleName> moduleImports = new ArrayList<>();
        for (ImportTree imported : tree.getImports()) {
            SpelledName spelled = TreeTypeUses.spelled(imported.getQualifiedIdentifier());
            if (isModuleImport(imported)) {
                moduleImports.add(new ModuleName(spelled.value()));
            } else if (spelled.simpleName().equals(ON_DEMAND)) {
                onDemandImports.add(spelled.qualifier().orElseThrow());
            } else {
                singleImports.add(spelled);
            }
        }
        return new TypeHeader.Scope(SourceDeclarations.packageName(this), singleImports, onDemandImports,
                moduleImports);
    }

    /**
     * Whether {@code imported} is a single-module-import declaration, such as {@code import module java.base;}, whose
     * qualified identifier names a module. {@code ImportTree.isModule()} tells, from Java 23 on; this generator is
     * built for Java 21, so it is called reflectively, and a javac that lacks it parses no module import at all.
     */
    private static boolean isModuleImport(ImportTree imported) {
        if (IS_MODULE.isEmpty()) {
            return false;
        }
        try {
            return (Boolean) IS_MODULE.get().invoke(imported);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("javac cannot tell whether an import names a module", failure);
        }
    }

    private static Optional<Method> isModuleMethod() {
        try {
            return Optional.of(ImportTree.class.getMethod("isModule"));
        } catch (NoSuchMethodException absent) {
            return Optional.empty();
        }
    }
}
