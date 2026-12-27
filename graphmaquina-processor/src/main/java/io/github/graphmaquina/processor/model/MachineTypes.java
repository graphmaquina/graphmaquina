package io.github.graphmaquina.processor.model;

import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.List;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;

/**
 * The types of a machine: its facade interface, the entity, the state enum and the transition enum, with the
 * constants of both enums in declaration order.
 */
public record MachineTypes(TypeElement facade, DeclaredType entity, TypeElement entityElement, DeclaredType states,
                           TypeElement statesElement, List<StateName> stateNames, DeclaredType transitions,
                           TypeElement transitionsElement, List<TransitionName> transitionNames) {

    public MachineTypes {
        stateNames = List.copyOf(stateNames);
        transitionNames = List.copyOf(transitionNames);
    }

    public SimpleName entityName() {
        return ElementNames.simple(entityElement);
    }

    public SimpleName statesName() {
        return ElementNames.simple(statesElement);
    }

    public SimpleName transitionsName() {
        return ElementNames.simple(transitionsElement);
    }
}
