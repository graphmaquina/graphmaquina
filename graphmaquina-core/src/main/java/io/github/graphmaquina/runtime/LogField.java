package io.github.graphmaquina.runtime;

import io.github.graphmaquina.api.FailureKind;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.OutcomeCode;
import io.github.graphmaquina.api.RejectionKind;
import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.internal.Texts;
import io.github.graphmaquina.name.GuardName;
import java.util.Optional;

/**
 * The fields that several lines of the call log have, so that a field reads the same in every line that has it: a
 * space, the field's name, {@code =} and its value. Each is written through the method that takes what the field holds,
 * and a line is only built once its level is known to be logged. A field that one line alone has is written by that
 * line.
 */
enum LogField {
    /** The code of an outcome. */
    CODE,
    /** How many cascades or exits the step is below the root's. */
    DEPTH,
    /** How long the call, the check or the callback took. */
    ELAPSED,
    /** What was thrown. */
    ERROR,
    /** The guard that refused. */
    GUARD,
    /** The kind of what the line is about: an edge, a rejection or a failure. */
    KIND,
    /** The entity whose commit made a watch look for its owner. */
    MOVED,
    /** The state of the parent that holds the sub-machine. */
    NODE,
    /** The entity that holds a sub-machine. */
    PARENT,
    /** Why, as given: the text is quoted and not escaped. */
    REASON,
    /** The state an entity is in, or was read in. */
    STATE,
    /** The machine that watches the entity a commit moved. */
    WATCHER;

    /** The field as the log names it: its constant in lower case. */
    private final String label = Texts.describeWords(this);

    static String showCode(OutcomeCode code) {
        return CODE.show(code.name());
    }

    static String showDepth(int depth) {
        return DEPTH.show(depth);
    }

    /** The time since {@code startNanos}, a {@code System.nanoTime()}, read now. */
    static String showElapsed(long startNanos) {
        return ELAPSED.show(CallLog.showMicros(System.nanoTime() - startNanos));
    }

    /** {@code error} as {@link CallLog#show} prints it. */
    static String showError(Throwable error) {
        return ERROR.show(CallLog.show(error));
    }

    /** The class of {@code error} alone, for a line that must not read its message. */
    static String showErrorClass(Throwable error) {
        return ERROR.show(error.getClass().getName());
    }

    /** Nothing for a failure that named no kind. */
    static String showFailureKind(Optional<Class<? extends FailureKind>> kind) {
        return kind.isPresent() ? KIND.show(kind.get().getSimpleName()) : "";
    }

    static String showKind(TransitionKind kind) {
        return KIND.show(kind.name());
    }

    static String showKind(RejectionKind kind) {
        return KIND.show(kind.name());
    }

    /** Nothing for a refusal that no guard made. */
    static String showGuard(Optional<GuardName> guard) {
        return guard.isPresent() ? GUARD.show(guard.get()) : "";
    }

    static String showNode(Enum<?> node) {
        return NODE.show(node.name());
    }

    static String showParent(EntityRef parent) {
        return PARENT.show(CallLog.show(parent));
    }

    static String showReason(String reason) {
        return REASON.show("\"" + reason + "\"");
    }

    static String showState(Enum<?> state) {
        return STATE.show(state.name());
    }

    /** The two fields of a lookup of an owner: who watches, and the entity that moved. */
    static String showWatch(MachineKey<?, ?, ?> watcher, EntityRef moved) {
        return WATCHER.show(watcher) + MOVED.show(CallLog.show(moved));
    }

    private String show(Object value) {
        return " " + label + "=" + value;
    }
}
