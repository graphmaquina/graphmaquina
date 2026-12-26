package io.github.graphmaquina.codegen.source;

import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.name.TypeParameterName;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.TypeParameterElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.type.WildcardType;

/**
 * Translates the type mirrors of a classpath binary into the {@link TypeUse}s of its header, and spells a mirror for
 * the owner of a method's type parameters and for the class literals of an annotation. A mirror is resolved
 * already: it names each type by its canonical name and knows the declaration that owns each of its type variables.
 *
 * <p>{@link TreeTypeUses} reads the original sources into the same model from their syntax, unresolved, where only the
 * type parameters in scope tell a type variable from a type. The two produce one model from two different ones,
 * resolved types and syntax, so they share no reading.</p>
 */
final class MirrorTypeUses {

    private MirrorTypeUses() {
    }

    /**
     * The use {@code mirror} is; every type it names is added to {@code referenced}. A type missing from the classpath,
     * which the class file names with its arguments and its owner all the same, is read like any other.
     */
    static TypeUse use(TypeMirror mirror, Set<TypeElement> referenced) {
        switch (mirror.getKind()) {
            case DECLARED, ERROR -> {
                DeclaredType declared = (DeclaredType) mirror;
                List<TypeUse> arguments = new ArrayList<>();
                for (TypeMirror argument : declared.getTypeArguments()) {
                    arguments.add(use(argument, referenced));
                }
                TypeMirror enclosing = declared.getEnclosingType();
                Optional<TypeUse> owner = enclosing.getKind() == TypeKind.NONE
                        ? Optional.empty()
                        : Optional.of(use(enclosing, referenced));
                TypeElement type = (TypeElement) declared.asElement();
                referenced.add(type);
                return new TypeUse.Declared(SpelledName.of(typeName(declared)), arguments, owner);
            }
            case TYPEVAR -> {
                TypeParameterElement parameter = (TypeParameterElement) ((TypeVariable) mirror).asElement();
                return new TypeUse.Variable(new TypeParameterName(parameter.getSimpleName().toString()),
                        key(parameter));
            }
            case ARRAY -> {
                return new TypeUse.Array(use(((ArrayType) mirror).getComponentType(), referenced));
            }
            case WILDCARD -> {
                WildcardType wildcard = (WildcardType) mirror;
                if (wildcard.getExtendsBound() != null) {
                    return new TypeUse.Wildcard(Optional.of(use(wildcard.getExtendsBound(), referenced)),
                            Optional.empty());
                }
                if (wildcard.getSuperBound() != null) {
                    return new TypeUse.Wildcard(Optional.empty(),
                            Optional.of(use(wildcard.getSuperBound(), referenced)));
                }
                return TypeUse.Wildcard.unbounded();
            }
            case BOOLEAN, BYTE, SHORT, INT, LONG, CHAR, FLOAT, DOUBLE, VOID -> {
                return new TypeUse.Primitive(mirror.getKind());
            }
            default -> {
                return TypeUse.Declared.of(new SpelledName(mirror.toString()));
            }
        }
    }

    /** The identity of a type parameter, whether its generic owner is a type or a method declaration. */
    private static TypeParameterKey key(TypeParameterElement parameter) {
        Element generic = parameter.getGenericElement();
        if (generic instanceof TypeElement type) {
            return new TypeParameterKey(new TypeParameterKey.OfType(typeName(type)),
                    position(type.getTypeParameters(), parameter));
        }
        ExecutableElement method = (ExecutableElement) generic;
        return new TypeParameterKey(methodOwner(method), position(method.getTypeParameters(), parameter));
    }

    private static TypeParameterKey.Owner methodOwner(ExecutableElement method) {
        List<RenderedType> parameterTypes = new ArrayList<>();
        for (VariableElement parameter : method.getParameters()) {
            parameterTypes.add(rendered(parameter.asType()));
        }
        return new TypeParameterKey.OfMethod(typeName((TypeElement) method.getEnclosingElement()),
                new MemberName(method.getSimpleName().toString()), parameterTypes);
    }

    /** Type parameter names are unique inside their own declaration, so a name identifies the position. */
    private static int position(List<? extends TypeParameterElement> parameters,
            TypeParameterElement parameter) {
        for (int index = 0; index < parameters.size(); index++) {
            if (parameters.get(index).getSimpleName().contentEquals(parameter.getSimpleName())) {
                return index;
            }
        }
        return 0;
    }

    /** The name {@code mirror}, the class literal of an annotation, spells. */
    static SpelledName spelled(TypeMirror mirror) {
        return new SpelledName(rendered(mirror).value());
    }

    /**
     * Renders a mirror for the owner of a method's type parameters or an annotation's class literal; a type variable
     * renders as its own simple name.
     */
    private static RenderedType rendered(TypeMirror mirror) {
        switch (mirror.getKind()) {
            case DECLARED, ERROR -> {
                DeclaredType declared = (DeclaredType) mirror;
                RenderedType name = RenderedType.of(typeName(declared));
                if (declared.getTypeArguments().isEmpty()) {
                    return name;
                }
                List<RenderedType> arguments = new ArrayList<>();
                for (TypeMirror argument : declared.getTypeArguments()) {
                    arguments.add(rendered(argument));
                }
                return name.withArguments(arguments);
            }
            case TYPEVAR -> {
                return new RenderedType(((TypeVariable) mirror).asElement().getSimpleName().toString());
            }
            case ARRAY -> {
                return rendered(((ArrayType) mirror).getComponentType()).array();
            }
            case WILDCARD -> {
                WildcardType wildcard = (WildcardType) mirror;
                if (wildcard.getExtendsBound() != null) {
                    return rendered(wildcard.getExtendsBound()).asUpperBound();
                }
                if (wildcard.getSuperBound() != null) {
                    return rendered(wildcard.getSuperBound()).asLowerBound();
                }
                return RenderedType.WILDCARD;
            }
            case BOOLEAN, BYTE, SHORT, INT, LONG, CHAR, FLOAT, DOUBLE, VOID -> {
                // The text of the mirror itself would carry its type annotations.
                return new TypeUse.Primitive(mirror.getKind()).render();
            }
            default -> {
                return new RenderedType(mirror.toString());
            }
        }
    }

    /** The canonical name of a type, one missing from the classpath included, without its type annotations. */
    private static TypeName typeName(DeclaredType type) {
        return typeName((TypeElement) type.asElement());
    }

    private static TypeName typeName(TypeElement type) {
        return new TypeName(type.getQualifiedName().toString());
    }
}
