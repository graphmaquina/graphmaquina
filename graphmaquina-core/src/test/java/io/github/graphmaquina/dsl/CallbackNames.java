package io.github.graphmaquina.dsl;

import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.GuardName;

/** The names that several test classes of the DSL give to an action or a guard. */
final class CallbackNames {

    static final ActionName SUBMIT = new ActionName("submit");
    static final ActionName PUBLISH = new ActionName("publish");
    static final GuardName OPEN = new GuardName("open");

    private CallbackNames() { }
}
