package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.RenderedType;
import java.util.List;
import java.util.stream.Collectors;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.type.WildcardType;

/** Renders javac declaration types in the generator's canonical format, without type-use annotations. */
final class ManifestTypes {

    private ManifestTypes() { }

    /** The parameter types of {@code member}, none for a field. */
    static List<RenderedType> parameters(Element member) {
        return member instanceof ExecutableElement method ? method.getParameters().stream()
                .map((VariableElement parameter) -> render(parameter.asType())).toList() : List.of();
    }

    static RenderedType render(TypeMirror type) {
        return new RenderedType(rendered(type));
    }

    private static String rendered(TypeMirror type) {
        if (type instanceof DeclaredType declared) {
            TypeElement element = (TypeElement) declared.asElement();
            String name = declared.getEnclosingType().getKind() == TypeKind.NONE
                    ? element.getQualifiedName().toString()
                    : rendered(declared.getEnclosingType()) + '.' + element.getSimpleName();
            return declared.getTypeArguments().isEmpty() ? name : name + declared.getTypeArguments().stream()
                    .map(ManifestTypes::rendered).collect(Collectors.joining(", ", "<", ">"));
        }
        if (type instanceof ArrayType array) {
            return rendered(array.getComponentType()) + "[]";
        }
        if (type instanceof TypeVariable variable) {
            return variable.asElement().getSimpleName().toString();
        }
        if (type instanceof WildcardType wildcard) {
            if (wildcard.getExtendsBound() != null) {
                return "? extends " + rendered(wildcard.getExtendsBound());
            }
            return wildcard.getSuperBound() == null ? "?" : "? super " + rendered(wildcard.getSuperBound());
        }
        // The remaining declaration types are primitives or void; their kind omits any type annotations.
        return type.getKind().name().toLowerCase(java.util.Locale.ROOT);
    }
}
