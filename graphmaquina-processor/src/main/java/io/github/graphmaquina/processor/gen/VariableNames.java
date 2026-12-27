package io.github.graphmaquina.processor.gen;

import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.name.VariableName;
import io.github.graphmaquina.processor.model.ElementNames;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.TypeElement;

/** How a companion, a machine's or a set's, chooses identifiers that are legal and that nothing else in scope takes. */
final class VariableNames {

    private VariableNames() { }

    /**
     * The names no variable of a file that writes {@code written} may take: a variable would obscure the package or the
     * type that an identifier at the head of a type reference names. This is the one place where such an identifier is
     * compared with the name of a variable.
     */
    static Set<VariableName> obscuring(Written written) {
        Set<VariableName> names = new LinkedHashSet<>();
        for (SimpleName head : written.identifiers()) {
            names.add(new VariableName(head.value()));
        }
        return names;
    }

    /**
     * {@code prefix}, suffixed until it is a legal identifier nothing in {@code taken} claims; the answer joins
     * {@code taken}. A keyword is never legal, so a name derived from a type such as {@code Interface} becomes
     * {@code interface2}.
     */
    static VariableName unique(String prefix, Set<VariableName> taken) {
        return unique(prefix, VariableName::new, taken::add);
    }

    /** The same for the variable a companion declares as {@code role}. */
    static VariableName unique(CompanionVariable role, Set<VariableName> taken) {
        return unique(role.usualName(), taken);
    }

    /**
     * The same for the variable that holds the definition of a machine bound as a sub-machine, named after
     * {@code child}, what the file calls that machine by.
     */
    static VariableName definition(VariableName child, Set<VariableName> taken) {
        return unique(child + "Graph", taken);
    }

    /** The same for a variable that would take the name {@code wanted}. */
    static VariableName unique(VariableName wanted, Set<VariableName> taken) {
        return unique(wanted.value(), taken);
    }

    /**
     * {@code prefix}, a method's, followed by the smallest numeric suffix from {@code 2} that frees it when
     * {@code methods} holds it.
     */
    static MemberName uniqueMethod(String prefix, Set<MemberName> methods) {
        return unique(prefix, MemberName::new, (MemberName candidate) -> !methods.contains(candidate));
    }

    private static <N> N unique(String prefix, Function<String, N> fromText, Predicate<N> free) {
        String candidate = prefix;
        int suffix = 1;
        while (!SourceVersion.isName(candidate) || !free.test(fromText.apply(candidate))) {
            suffix++;
            candidate = prefix + suffix;
        }
        return fromText.apply(candidate);
    }

    /**
     * The name of the parameter that takes each class of {@code dependencies}, one entry per class, so a set names them
     * as its machines do. A name is the decapitalized simple name of the class; one that {@code reserved} already
     * holds, that an earlier class took, or that is a keyword ({@code Default} gives {@code default}) gets the smallest
     * numeric suffix from {@code 2} that frees it, so two classes sharing a simple name get a {@code 2} suffix.
     */
    static Map<TypeName, VariableName> parameters(List<TypeElement> dependencies, Set<VariableName> reserved) {
        Map<TypeName, VariableName> names = new LinkedHashMap<>();
        Set<VariableName> taken = new LinkedHashSet<>(reserved);
        for (TypeElement dependency : dependencies) {
            names.put(ElementNames.type(dependency), unique(decapitalized(ElementNames.simple(dependency)), taken));
        }
        return names;
    }

    /** The name a variable takes from the type it holds, which may be a keyword. */
    static VariableName decapitalized(SimpleName type) {
        return new VariableName(Character.toLowerCase(type.value().charAt(0)) + type.value().substring(1));
    }

    /** {@code names} as the arguments of a call or the parameters of a lambda. */
    static String joinNames(Collection<VariableName> names) {
        return names.stream().map(VariableName::value).collect(Collectors.joining(", "));
    }
}
