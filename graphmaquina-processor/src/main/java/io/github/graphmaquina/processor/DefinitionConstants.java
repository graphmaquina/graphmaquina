package io.github.graphmaquina.processor;

import io.github.graphmaquina.api.AutomaticChain;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Definition;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.processor.model.MachineTypes;
import java.util.List;
import java.util.Optional;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.VariableElement;

/**
 * What a {@code Definition} declares by enum constants: the state a machine starts in, the ones it ends in, the ones an
 * automatic cycle may cross, and the chain in which its automatic edges follow one another. The properties that hold
 * the state and the identity, which it names by a symbol, are for {@link PropertyResolver} to resolve.
 */
record DefinitionConstants(StateName initial, List<StateName> terminals, List<StateName> cycleAllowed,
        AutomaticChain automaticChain) {

    /**
     * The constants {@code definition} holds, its states read as states of {@code machine}. Empty when it omits the
     * initial state or names a state that is not one of {@code machine}, both of which javac has already refused.
     */
    static Optional<DefinitionConstants> read(Annotations.Values<Definition> definition, MachineTypes machine) {
        Optional<StateName> initial = definition.find(Definition.INITIAL)
                .flatMap((AnnotationValue value) -> TypedValues.state(value, machine));
        if (initial.isEmpty()) {
            return Optional.empty();
        }
        Optional<List<StateName>> terminals = TypedValues.states(definition.array(Definition.TERMINALS), machine);
        Optional<List<StateName>> cycleAllowed =
                TypedValues.states(definition.array(Definition.ALLOWS_CYCLE), machine);
        return terminals.isEmpty() || cycleAllowed.isEmpty()
                ? Optional.empty()
                : Optional.of(new DefinitionConstants(initial.get(), terminals.get(), cycleAllowed.get(),
                        automaticChain(definition)));
    }

    /** The chain declared, and the default when javac could not read the value, which it has already reported. */
    private static AutomaticChain automaticChain(Annotations.Values<Definition> definition) {
        return definition.find(Definition.AUTOMATIC_CHAIN)
                .filter((AnnotationValue value) -> value.getValue() instanceof VariableElement)
                .map((AnnotationValue value) -> TypedValues.enumConstant(value, AutomaticChain.class))
                .orElse(AutomaticChain.AFTER_COMMIT);
    }
}
