package io.github.graphmaquina.processor.model;

import io.github.graphmaquina.codegen.emit.SymbolNames;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.name.VariableName;
import io.github.graphmaquina.name.MachineName;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;

/** The names of javac's elements in the generator's types, and the ones the processor derives from them. */
public final class ElementNames {

    private ElementNames() {
    }

    /** The canonical name of {@code type}. */
    public static TypeName type(TypeElement type) {
        return new TypeName(type.getQualifiedName().toString());
    }

    /** The name of {@code type} alone. */
    public static SimpleName simple(TypeElement type) {
        return new SimpleName(type.getSimpleName().toString());
    }

    /** The name a message shows the machine of {@code facade} by. */
    public static MachineName machine(TypeElement facade) {
        return new MachineName(facade.getSimpleName().toString());
    }

    /** The name of {@code method}. */
    public static MemberName member(ExecutableElement method) {
        return new MemberName(method.getSimpleName().toString());
    }

    /** The name {@code parameter}, a method's, is declared with. */
    public static VariableName parameter(VariableElement parameter) {
        return new VariableName(parameter.getSimpleName().toString());
    }

    /** The package that declares {@code element}, however deeply it is nested. */
    public static PackageName packageOf(Element element) {
        Element current = element;
        while (!(current instanceof PackageElement)) {
            current = current.getEnclosingElement();
        }
        return new PackageName(((PackageElement) current).getQualifiedName().toString());
    }

    /**
     * The name of the companion of {@code declaration}, a facade or a set.
     *
     * @throws IllegalArgumentException if the name of the declaration does not normalize to the name of a companion
     */
    public static TypeName companionOf(TypeElement declaration) {
        PackageName owner = packageOf(declaration);
        return owner.type(SymbolNames.runtimeName(type(declaration).within(owner)));
    }
}
