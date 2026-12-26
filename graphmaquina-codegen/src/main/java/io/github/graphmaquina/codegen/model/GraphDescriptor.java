package io.github.graphmaquina.codegen.model;

import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.List;
import lombok.NonNull;

/**
 * One resolved {@code @GenerateGraphApi} machine: its facade, the package that facade is declared in, its
 * entity, its state enum and that enum's states, its transition enum and that enum's identifiers, and the
 * machine's declared peers.
 *
 * <p>{@code packageName} is the package of the facade exactly as its declaration spells it. It is carried here because
 * a canonical name alone cannot be split into a package and a nested type name without guessing, and the generated
 * vocabulary of the machine must land in that package.</p>
 *
 * <p>{@code stateType} and {@code transitionType} name the states a machine moves between and the identifiers of the
 * edges it moves along. The bootstrap resolves them to two distinct enums, but this record checks only that no
 * component is null. {@code states} and {@code transitions} keep the declaration order of their enums; the
 * annotation processor refuses a manifest whose lists no longer equal, in that order, the constants those enums
 * declare.</p>
 */
public record GraphDescriptor(@NonNull TypeName facade, @NonNull PackageName packageName,
        @NonNull RenderedType entityType, @NonNull TypeName stateType, @NonNull List<StateName> states,
        @NonNull TypeName transitionType, @NonNull List<TransitionName> transitions, @NonNull List<TypeName> peers,
        @NonNull SourceLocation origin) {

    public GraphDescriptor {
        states = List.copyOf(states);
        transitions = List.copyOf(transitions);
        peers = List.copyOf(peers);
    }
}
