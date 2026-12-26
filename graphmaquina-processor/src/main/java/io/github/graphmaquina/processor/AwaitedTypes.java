package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.model.GenerationModel;
import io.github.graphmaquina.codegen.model.GraphDescriptor;
import io.github.graphmaquina.codegen.model.MemberDescriptor;
import io.github.graphmaquina.codegen.model.PropertyDescriptor;
import io.github.graphmaquina.codegen.model.SymbolDescriptor;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.RenderedType;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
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
     * Whether javac cannot tell yet something {@code local}, what this compilation declares, is checked for: which
     * types the entity of a machine is or, as {@link #hide} says, which members a symbol stands for.
     */
    boolean hold(GenerationModel local) {
        for (GraphDescriptor graph : local.graphs()) {
            Optional<DeclaredType> machine = Optional
                    .ofNullable(CanonicalNames.type(members, graph.facade(), graph.packageName()))
                    .flatMap((TypeElement facade) -> StructuralChecks.findMachine(types, facade.asType()));
            if (machine.isPresent() && machine.get().getTypeArguments().stream().limit(1).anyMatch(this::open)) {
                return true;
            }
        }
        for (SymbolDescriptor symbol : local.symbols()) {
            Optional<TypeElement> host = Optional.ofNullable(CanonicalNames.type(members, symbol.host(),
                    CanonicalNames.packageOfMemberType(symbol.qualifiedName())));
            if (host.isPresent() && (symbol.candidates().stream()
                    .anyMatch((MemberDescriptor candidate) -> hide(host.get(), candidate))
                    || symbol.property().filter((PropertyDescriptor property) -> hide(host.get(), property))
                            .isPresent())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether javac cannot tell yet which member of {@code host} {@code candidate} is, or what it answers:
     * {@code host}, or a supertype a source declares, extends or implements a type javac has not resolved, which may
     * declare such a member, or declares one of its name and arity that takes such a type, which javac takes for any
     * other type, so that the method hides another one of that name; or the type of the candidate itself is, or
     * extends, one javac has not resolved. A type the host names anywhere else, such as the companion of the machine
     * it serves, is not awaited: nothing this processor checks depends on it.
     */
    boolean hide(TypeElement host, MemberDescriptor candidate) {
        return extendsUnresolved(host) || declared(host, candidate.name())
                .anyMatch((Element member) -> unsettled(member, candidate));
    }

    /**
     * Whether javac cannot tell yet how {@code property} is read and written: a method that may write it takes a type
     * javac has not resolved, which hides the writer, or what a member that may read it answers extends such a type.
     */
    private boolean hide(TypeElement host, PropertyDescriptor property) {
        MemberName name = property.logicalName();
        return Accessors.writerNames(name).stream().flatMap((MemberName writer) -> declared(host, writer))
                .anyMatch(this::takesUnresolved)
                || Stream.concat(Stream.of(property.declarationName()), Accessors.readerNames(name).stream())
                        .flatMap((MemberName reader) -> declared(host, reader))
                        .anyMatch((Element member) -> open(answer(member)));
    }

    /** Whether {@code member} is a method with a parameter that javac takes for any type, as it has not resolved it. */
    private boolean takesUnresolved(Element member) {
        return member instanceof ExecutableElement method && method.getParameters().stream()
                .anyMatch((VariableElement parameter) ->
                        types.erasure(parameter.asType()).getKind() == TypeKind.ERROR);
    }

    /** The members named {@code name} that {@code host} and its supertypes declare, as far as sources declare them. */
    private Stream<Element> declared(TypeElement host, MemberName name) {
        return sources(host).stream().flatMap((TypeElement type) -> members.declared(type, name).stream());
    }

    private static TypeMirror answer(Element member) {
        return member instanceof ExecutableElement method ? method.getReturnType() : member.asType();
    }

    private boolean unsettled(Element member, MemberDescriptor candidate) {
        List<RenderedType> parameters = ManifestTypes.parameters(member);
        return parameters.size() == candidate.parameterTypes().size() && takesUnresolved(member)
                || parameters.equals(candidate.parameterTypes())
                && (unresolved(answer(member)) || open(answer(member)));
    }

    private boolean open(TypeMirror type) {
        return type.getKind() == TypeKind.DECLARED && extendsUnresolved((TypeElement) types.asElement(type));
    }

    /** Whether {@code type}, or a supertype a source declares, extends or implements a type javac has not resolved. */
    private boolean extendsUnresolved(TypeElement type) {
        return sources(type).stream().flatMap((TypeElement source) -> supertypes(source).stream())
                .anyMatch((TypeMirror supertype) -> supertype.getKind() == TypeKind.ERROR);
    }

    /** {@code type} and its supertypes, direct or not, as far as sources declare them. */
    private List<TypeElement> sources(TypeElement type) {
        if (!fromSource(members.elements(), type)) {
            return List.of();
        }
        List<TypeElement> sources = new ArrayList<>(List.of(type));
        for (TypeMirror supertype : supertypes(type)) {
            if (supertype.getKind() == TypeKind.DECLARED) {
                sources.addAll(sources((TypeElement) types.asElement(supertype)));
            }
        }
        return sources;
    }

    private static List<TypeMirror> supertypes(TypeElement type) {
        List<TypeMirror> supertypes = new ArrayList<>(type.getInterfaces());
        supertypes.add(type.getSuperclass());
        return supertypes;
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
