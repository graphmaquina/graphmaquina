package io.github.graphmaquina.processor.gen;

import io.github.graphmaquina.annotation.internal.CompanionMethod;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.name.VariableName;
import io.github.graphmaquina.processor.model.ElementNames;
import io.github.graphmaquina.processor.model.MachineModel;
import io.github.graphmaquina.processor.model.MachineTypes;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.TypeElement;
import javax.lang.model.util.Elements;

/**
 * The names a machine's companion gives its variables and its private methods. {@code reserved} holds the names no
 * later variable takes: the identifiers the file writes at the head of a type reference, which a variable would
 * obscure, and the names of its field, of the parameters of its constructor, {@code async} and {@code transitionsFrom},
 * which {@code machine}, {@code call} and {@code state} hold, of the graph's builder and of the parameter of every
 * catch clause; {@code definitions} and {@code parameters} are the parameters of {@code graph(...)}, the definitions of
 * the children by the name of their facade and the classes with instance members by their own,
 * {@code receiverExpressions} is what reaches an instance member of each of those classes, and {@code entity} names the
 * entity wherever a method other than an operation, or a lambda, takes it. {@code rethrow} is empty when no lambda
 * catches anything. {@code builder} names the variable that holds the graph's builder, and the parameter of each
 * private method that declares part of the graph, the methods {@code part} names followed by their number, starting at
 * {@code 1}; {@code structurePart} names those of {@code structure()} the same way, and both are empty for a graph one
 * method declares. {@code method} is the one that declares the graph with these variables.
 */
record MachineVariables(CompanionMethod method, Set<VariableName> reserved, VariableName machine,
                        VariableName state, VariableName call, Map<TypeName, VariableName> definitions,
                        Map<TypeName, VariableName> parameters, Map<TypeName, String> receiverExpressions,
                        VariableName entity, Optional<Rethrow> rethrow, VariableName builder,
                        Optional<MemberName> part, Optional<MemberName> structurePart) {

    /**
     * The names for the companion of {@code model}, chosen once the file knows what it writes: no variable takes an
     * identifier {@code written} holds, whether {@link Names} or a rendering of {@link TypeSource} writes it.
     * {@code catches} is whether a lambda catches anything.
     */
    static MachineVariables of(MachineModel model, Written written, boolean catches, Elements elements) {
        TypeElement facade = model.types().facade();
        Set<VariableName> reserved = VariableNames.obscuring(written);
        VariableName machine = VariableNames.unique(CompanionVariable.STATE_MACHINE, reserved);
        VariableName call = VariableNames.unique(CompanionVariable.CALL, reserved);
        VariableName state = VariableNames.unique(CompanionVariable.STATE, reserved);
        VariableName builder = VariableNames.unique(CompanionVariable.GRAPH, reserved);
        Optional<Rethrow> rethrow = catches ? Optional.of(Rethrow.of(facade, reserved, elements)) : Optional.empty();
        int parts = GraphStatements.parts(GraphStatements.declarations(model));
        Set<MemberName> methods = new LinkedHashSet<>();
        if (parts > 0) {
            methods.addAll(Rethrow.methodNames(facade, elements));
            rethrow.map(Rethrow::method).ifPresent(methods::add);
        }
        Map<TypeName, VariableName> parameters = VariableNames.parameters(model.instanceDependencies(), reserved);
        Set<VariableName> named = new LinkedHashSet<>(reserved);
        named.addAll(parameters.values());
        Map<TypeName, VariableName> definitions = new LinkedHashMap<>();
        for (MachineTypes child : model.children()) {
            definitions.put(ElementNames.type(child.facade()), VariableNames.definition(
                    VariableNames.decapitalized(ElementNames.simple(child.facade())), named));
        }
        Map<TypeName, String> receiverExpressions = new LinkedHashMap<>();
        parameters.forEach((TypeName host, VariableName name) -> receiverExpressions.put(host, name.value()));
        Set<VariableName> declared = new LinkedHashSet<>(reserved);
        declared.addAll(definitions.values());
        declared.addAll(parameters.values());
        return new MachineVariables(CompanionMethod.GRAPH, Set.copyOf(reserved), machine, state, call, definitions,
                parameters, receiverExpressions, entityParameter(model, declared), rethrow, builder,
                partName(new MemberName("graphPart"), methods, parts),
                partName(new MemberName("structurePart"), methods, parts));
    }

    /**
     * The decapitalised entity name, suffixed with {@code Entity} when it is a keyword ({@code Case} gives
     * {@code case}), or when {@code taken} already claims it; a suffixed name still taken gets a numeric suffix as
     * well.
     */
    private static VariableName entityParameter(MachineModel model, Set<VariableName> taken) {
        VariableName name = VariableNames.decapitalized(ElementNames.simple(model.types().entityElement()));
        return SourceVersion.isName(name.value()) && !taken.contains(name)
                ? name : VariableNames.unique(name + "Entity", taken);
    }

    /**
     * The name the private methods that declare part of the graph are named by, each followed by its number from
     * {@code 1} to {@code parts}: {@code stem}, {@code graphPart} for {@code graph(...)} and {@code structurePart}
     * for {@code structure()}, with as many underscores after it as it takes for none of those names to be one of
     * {@code methods}, the ones the facade declares or inherits and the one that throws on what a lambda caught. Empty
     * when {@code parts} is zero.
     */
    private static Optional<MemberName> partName(MemberName stem, Set<MemberName> methods, int parts) {
        if (parts == 0) {
            return Optional.empty();
        }
        MemberName part = stem;
        boolean free = false;
        while (!free) {
            free = true;
            for (int number = 1; number <= parts && free; number++) {
                free = !methods.contains(new MemberName(part.value() + number));
            }
            if (!free) {
                part = new MemberName(part + "_");
            }
        }
        return Optional.of(part);
    }

    /** Every name a lambda of {@code graph(...)} may not take. */
    Set<VariableName> taken() {
        Set<VariableName> taken = new LinkedHashSet<>(definitions.values());
        taken.addAll(parameters.values());
        taken.addAll(reserved);
        return taken;
    }

    /** The parameter of a guard's or an action's lambda. */
    VariableName contextParameter() {
        return VariableNames.unique(CompanionVariable.CONTEXT, taken());
    }

    /** The parameter of a lambda that takes an entity of {@code peer}, a machine that is watched or bound. */
    VariableName peerParameter(MachineTypes peer) {
        return VariableNames.unique(VariableNames.decapitalized(peer.entityName()), taken());
    }

    /**
     * The three parameters of a condition lambda. They are named against one another as well as against the
     * enclosing method, because an entity type named {@code Peers} or {@code View} would otherwise give the
     * lambda two parameters of one name.
     */
    List<VariableName> conditionParameters() {
        Set<VariableName> taken = taken();
        return List.of(VariableNames.unique(entity, taken), VariableNames.unique(CompanionVariable.PEERS, taken),
                VariableNames.unique(CompanionVariable.VIEW, taken));
    }

    /**
     * Names of a contextual hook lambda's parameters, distinct from each other and from the enclosing method's,
     * because an entity type named {@code Commit} would otherwise give the lambda two parameters of one name.
     */
    List<VariableName> hookParameters() {
        Set<VariableName> taken = taken();
        return List.of(VariableNames.unique(entity, taken), VariableNames.unique(CompanionVariable.COMMIT, taken));
    }

    /**
     * The variables {@code structure()} declares the graph with: these, but without parameters for the classes with
     * instance members, each of which is reached through its expression in {@code unboundExpressions}, and with its
     * private methods named after {@code structurePart}. Its variables that hold the definitions of the children keep
     * the names of the parameters of {@code graph(...)}, so its lambdas keep clear of them too.
     */
    MachineVariables unbound(Map<TypeName, String> unboundExpressions) {
        return new MachineVariables(CompanionMethod.STRUCTURE, reserved, machine, state, call, definitions, Map.of(),
                Map.copyOf(unboundExpressions), entity, rethrow, builder, structurePart, structurePart);
    }
}
