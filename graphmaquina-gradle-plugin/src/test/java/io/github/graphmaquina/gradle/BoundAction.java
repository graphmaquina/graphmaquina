package io.github.graphmaquina.gradle;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * The actions of {@code fx.Actions} that a facade of {@link PluginFixture#orders} binds: the operation of the facade,
 * named like the action, and the symbol the generator gives it.
 */
@Getter
@RequiredArgsConstructor
enum BoundAction {

    APPROVE("approve", "Approve"),
    ACCEPT("accept", "Accept"),

    /** Spelled with an accent, as a project kept in ISO-8859-1 may spell it. */
    APPROVE_ACCENTED("approveRésumé", "ApproveRésumé");

    private final String operation;

    /** The simple name of the symbol, nested in {@code fx.ActionsRefs}. */
    private final String symbol;
}
