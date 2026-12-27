package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.emit.SymbolNames;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SpelledName;
import java.util.List;
import java.util.stream.Collectors;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeMirror;

/**
 * A static method that a companion declares, a machine's {@code graph} and {@code structure} or a set's
 * {@code builder}, as a diagnostic refuses the instance methods that would clash with it.
 *
 * @param signatureText the method with the simple names of the classes it takes, such as {@code name(A, B)}
 * @param companionText the companion that declares it
 * @param takenDescription what it takes, in words
 */
record CompanionFactory(String signatureText, String companionText, String takenDescription) {

    /** The method {@code name} of the companion of {@code declaration}, a facade or a set, over {@code parameters}. */
    static CompanionFactory of(SimpleName declaration, MemberName name, List<TypeMirror> parameters,
            String takenDescription) {
        String classes = parameters.stream()
                .map((TypeMirror parameter) -> ((DeclaredType) parameter).asElement().getSimpleName().toString())
                .collect(Collectors.joining(", "));
        return new CompanionFactory(name + "(" + classes + ")", describeCompanion(declaration), takenDescription);
    }

    /**
     * The companion of the facade or set named {@code declaration}, as a diagnostic names it: {@code the generated
     * <Name>Runtime}, or {@code the companion of <declaration>} when that name has no PascalCase form, which the
     * processor refuses as {@code SG603} while it checks the declaration all the same.
     */
    private static String describeCompanion(SimpleName declaration) {
        try {
            return "the generated " + SymbolNames.runtimeName(new SpelledName(declaration.value()));
        } catch (IllegalArgumentException unnamed) {
            return Refusals.describeCompanionOf(declaration);
        }
    }

    /** Refuses a method that the facade or the set declares itself. */
    String describeMethodClash() {
        return describeClash() + ": give the method another name";
    }

    /** Refuses an accessor that the set declares itself. */
    String describeAccessorClash() {
        return describeClash() + ": give the accessor another name";
    }

    private String describeClash() {
        return signatureText + " is the static " + signatureText + " " + companionText + " declares, which takes "
                + takenDescription;
    }

    /** Refuses {@code clashing}, a method that {@code type}, a facade or a set, inherits. */
    String describeInheritedClash(TypeElement type, ExecutableElement clashing) {
        return type.getSimpleName() + " inherits " + signatureText + " from "
                + ((TypeElement) clashing.getEnclosingElement()).getQualifiedName() + ", but " + companionText
                + " declares a static " + signatureText + ", which takes " + takenDescription
                + ": give that method another name";
    }
}
