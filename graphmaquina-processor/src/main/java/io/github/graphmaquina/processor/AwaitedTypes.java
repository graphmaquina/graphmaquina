package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.model.MemberDescriptor;
import io.github.graphmaquina.codegen.model.SymbolDescriptor;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.WildcardType;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import javax.tools.JavaFileObject;
import lombok.RequiredArgsConstructor;

/**
 * Tells where a source names a type javac has not resolved, which another processor may bring in a later round, and
 * what this processor would read or write there is not yet what it will be.
 *
 * <p>Only a type a source names is awaited: javac resolves it in a later round or refuses the compilation. A type a
 * class file names and the classpath lacks stays missing, and a compilation that does not use it is still valid.</p>
 */
@RequiredArgsConstructor
final class AwaitedTypes {

    private final MemberIndex members;
    private final Types types;

    /**
     * Whether a method the facade {@code facade} declares takes a type javac has not resolved, type arguments, bounds
     * and array components included. The companion writes that type by its qualified name, which only a resolved type
     * has: until then javac gives it the name the facade spells.
     */
    static boolean taken(TypeElement facade) {
        for (ExecutableElement method : ElementFilter.methodsIn(facade.getEnclosedElements())) {
            for (VariableElement parameter : method.getParameters()) {
                if (unresolved(parameter.asType())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Whether javac cannot tell yet, as {@link #hide(TypeElement, String, int)} says, which methods one of
     * {@code symbols}, the symbols of this compilation, stands for.
     */
    boolean hide(List<SymbolDescriptor> symbols) {
        for (SymbolDescriptor symbol : symbols) {
            Optional<TypeElement> host = Optional.ofNullable(CanonicalNames.type(members, symbol.host(),
                    CanonicalNames.packageOfMemberType(symbol.qualifiedName())));
            if (host.isPresent() && symbol.candidates().stream().anyMatch((MemberDescriptor candidate) ->
                    hide(host.get(), candidate.name(), candidate.parameterTypes().size()))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether javac cannot tell yet which methods named {@code name} with {@code arity} parameters {@code host} has:
     * {@code host}, or a supertype a source declares, extends or implements a type javac has not resolved, which may
     * declare such a method, or declares one that takes such a type, which javac takes for any other type, so that
     * the method hides another one of that name. A type the host names anywhere else, such as the companion of the
     * machine it serves, is not awaited: no overload depends on it.
     */
    boolean hide(TypeElement host, String name, int arity) {
        if (!fromSource(members.elements(), host)) {
            return false;
        }
        for (Element member : members.declared(host, name)) {
            if (member instanceof ExecutableElement method && method.getParameters().size() == arity
                    && method.getParameters().stream().anyMatch((VariableElement parameter) ->
                            types.erasure(parameter.asType()).getKind() == TypeKind.ERROR)) {
                return true;
            }
        }
        List<TypeMirror> supertypes = new ArrayList<>(host.getInterfaces());
        supertypes.add(host.getSuperclass());
        for (TypeMirror supertype : supertypes) {
            if (supertype.getKind() == TypeKind.ERROR || supertype.getKind() == TypeKind.DECLARED
                    && hide((TypeElement) types.asElement(supertype), name, arity)) {
                return true;
            }
        }
        return false;
    }

    /** The file javac read {@code type} from, empty where the environment cannot tell. */
    static Optional<JavaFileObject> file(Elements elements, TypeElement type) {
        try {
            return Optional.ofNullable(elements.getFileObjectOf(type));
        } catch (UnsupportedOperationException unsupported) {
            return Optional.empty();
        }
    }

    /** Whether javac read {@code type} from a source. */
    static boolean fromSource(Elements elements, TypeElement type) {
        return file(elements, type)
                .filter((JavaFileObject read) -> read.getKind() == JavaFileObject.Kind.SOURCE).isPresent();
    }

    private static boolean unresolved(TypeMirror type) {
        return type.getKind() == TypeKind.ERROR || switch (type) {
            case ArrayType array -> unresolved(array.getComponentType());
            case DeclaredType declared -> unresolved(declared.getEnclosingType())
                    || declared.getTypeArguments().stream().anyMatch(AwaitedTypes::unresolved);
            case WildcardType wildcard -> wildcard.getExtendsBound() != null && unresolved(wildcard.getExtendsBound())
                    || wildcard.getSuperBound() != null && unresolved(wildcard.getSuperBound());
            default -> false;
        };
    }
}
