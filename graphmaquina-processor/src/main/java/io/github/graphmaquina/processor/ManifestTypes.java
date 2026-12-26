package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.processor.model.ElementNames;
import java.util.List;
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
        if (type instanceof DeclaredType declared) {
            TypeElement element = (TypeElement) declared.asElement();
            RenderedType raw = declared.getEnclosingType().getKind() == TypeKind.NONE
                    ? RenderedType.of(ElementNames.type(element))
                    : render(declared.getEnclosingType()).member(new SimpleName(element.getSimpleName().toString()));
            return declared.getTypeArguments().isEmpty() ? raw
                    : raw.withArguments(declared.getTypeArguments().stream().map(ManifestTypes::render).toList());
        }
        if (type instanceof ArrayType array) {
            return render(array.getComponentType()).array();
        }
        if (type instanceof TypeVariable variable) {
            return new RenderedType(variable.asElement().getSimpleName().toString());
        }
        if (type instanceof WildcardType wildcard) {
            if (wildcard.getExtendsBound() != null) {
                return render(wildcard.getExtendsBound()).asUpperBound();
            }
            return wildcard.getSuperBound() == null ? RenderedType.WILDCARD
                    : render(wildcard.getSuperBound()).asLowerBound();
        }
        // The remaining declaration types are primitives or void; their kind omits any type annotations.
        return new RenderedType(type.getKind().name().toLowerCase(java.util.Locale.ROOT));
    }
}
