package io.github.graphmaquina.name;

/** The name of a callback of any kind, for a place that holds several kinds at once, such as the order they ran in. */
public sealed interface CallbackName permits ActionName, ConditionName, GuardName, HookName {

    /** The name as text, never blank. */
    String value();
}
