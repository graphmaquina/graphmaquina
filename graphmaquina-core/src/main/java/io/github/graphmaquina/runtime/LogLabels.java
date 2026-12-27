package io.github.graphmaquina.runtime;

/**
 * The labels of the fields that several classes of the engine write in the lines of the call log, each declared once,
 * so that a field reads the same in every line that has it. A quoted value is closed by the line that writes it. Each
 * constant is a constant expression, so a class that uses one does not load this one.
 */
final class LogLabels {

    /** The code of an outcome. */
    static final String CODE_PREFIX = " code=";

    /** How long the call, the check or the callback took. */
    static final String ELAPSED_PREFIX = " elapsed=";

    /** What was thrown. */
    static final String ERROR_PREFIX = " error=";

    /** The failure kind an action reported. The kind of a rejection and the kind of an edge are other fields. */
    static final String FAILURE_KIND_PREFIX = " kind=";

    /** The guard that refused. */
    static final String GUARD_PREFIX = " guard=";

    /** The state of the parent that holds the sub-machine. */
    static final String NODE_PREFIX = " node=";

    /** The entity that holds a sub-machine. */
    static final String PARENT_PREFIX = " parent=";

    /** Why, as given: the text that follows is not escaped, and the line closes its quote. */
    static final String REASON_PREFIX = " reason=\"";

    private LogLabels() { }
}
