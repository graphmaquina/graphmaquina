package io.github.graphmaquina.processor.gen;

import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.VariableName;

/**
 * What a companion, a machine's or a set's, declares a variable for whatever the application declares. A variable is
 * named after its role, suffixed where {@link VariableNames#unique} finds that name taken.
 */
enum CompanionVariable {

    /** The state machine a machine's companion calls. */
    STATE_MACHINE,
    /** The entity a method or a lambda takes. */
    ENTITY,
    /** The state a method or a lambda takes. */
    STATE,
    /** The identifier a selector method takes. */
    TRANSITION,
    /** The call {@code async(...)} submits. */
    CALL,
    /** The builder a graph is declared on. */
    GRAPH,
    /** The context a guard or an action takes. */
    CONTEXT,
    /** The peers a watch condition takes. */
    PEERS,
    /** The view of the peers a watch condition takes. */
    VIEW,
    /** The commit a contextual hook takes. */
    COMMIT,
    /** What a call threw. */
    FAILURE,
    /** The registry a set's companion keeps. */
    MACHINE_REGISTRY,
    /** The builder of the registry. */
    REGISTRY,
    /** Whether the builder of a set was used. */
    USED,
    /** The timeout the asynchronous machines of a set share. */
    ASYNC_TIMEOUT;

    VariableName usualName() {
        return new VariableName(MemberName.of(this).value());
    }
}
