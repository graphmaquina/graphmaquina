package io.github.graphmaquina.processor;

import io.github.graphmaquina.annotation.internal.SymbolKind;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.source.PropertyNames;
import io.github.graphmaquina.processor.model.Binding;
import io.github.graphmaquina.processor.model.ElementNames;
import io.github.graphmaquina.processor.model.Property;
import java.util.ArrayList;
import java.util.List;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import lombok.RequiredArgsConstructor;

/**
 * Resolves property accessors by the naming conventions: readers p()/getP()/isP() and writers setP(x)/p(x), each
 * in the order they are tried.
 */
@RequiredArgsConstructor
final class Accessors {

    private final Signatures signatures;

    /**
     * Every public instance method {@code owner} has under {@code name} with {@code arity} parameters,
     * inherited ones included, looked up among the members the round's {@link MemberIndex} lists for the owner once,
     * however many names are probed on it. Which of them suits a use is decided on its signature as a member of the
     * owner, never on the order they are found in.
     */
    List<ExecutableElement> methods(DeclaredType owner, MemberName name, int arity) {
        List<ExecutableElement> found = new ArrayList<>();
        for (Element member : signatures.members().all((TypeElement) owner.asElement(), name.value())) {
            if (member.getKind() == ElementKind.METHOD) {
                ExecutableElement method = (ExecutableElement) member;
                if (isPublicInstance(method) && method.getParameters().size() == arity) {
                    found.add(method);
                }
            }
        }
        return found;
    }

    /** The property whose accessor is {@code method}, read as a member of {@code owner}. */
    Property property(DeclaredType owner, ExecutableElement method) {
        return new Property(ElementNames.member(method),
                new Binding((TypeElement) owner.asElement(), method, signatures.asMemberOf(owner, method),
                        SymbolKind.PROPERTY, List.of(), false, false));
    }

    /** The names a reader of {@code property} may have, in the order they are tried. */
    static List<MemberName> readerNames(MemberName property) {
        String capitalized = capitalize(property);
        return List.of(property, new MemberName(PropertyNames.GETTER_PREFIX + capitalized),
                new MemberName(PropertyNames.BOOLEAN_GETTER_PREFIX + capitalized));
    }

    /** The names a writer of {@code property} may have, in the order they are tried. */
    static List<MemberName> writerNames(MemberName property) {
        return List.of(new MemberName("set" + capitalize(property)), property);
    }

    static boolean isPublicInstance(ExecutableElement method) {
        return method.getModifiers().contains(Modifier.PUBLIC) && !method.getModifiers().contains(Modifier.STATIC);
    }

    private static String capitalize(MemberName property) {
        return Character.toUpperCase(property.value().charAt(0)) + property.value().substring(1);
    }
}
