package io.github.graphmaquina.test;

import io.github.graphmaquina.api.FailureKind;
import io.github.graphmaquina.api.FlowKey;
import lombok.NonNull;

/**
 * What a failed assertion checked: the property that {@link GraphAssertionError#property()} answers. The assertions of
 * this module check a {@link FixedProperty} or, where the property names a position, a key or a type too, one of the
 * records below. An assertion helper of your own can check any of them, or implement this interface, with an enum of
 * its own for instance.
 */
public interface CheckedProperty {

    /** The property as a failure message shows it. */
    String label();

    /** Whether a list holds an element at {@code index}. */
    record IndexPresent(int index) implements CheckedProperty {

        @Override
        public String label() {
            return "index " + index + " present";
        }

        @Override
        public String toString() {
            return label();
        }
    }

    /** Whether an edge leads to the node at {@code index} of a path from the node before it. */
    record PathStep(int index) implements CheckedProperty {

        @Override
        public String label() {
            return FixedProperty.PATH + "[" + index + "]";
        }

        @Override
        public String toString() {
            return label();
        }
    }

    /** The value a flow holds under {@code key}. */
    record FlowValue(@NonNull FlowKey<?> key) implements CheckedProperty {

        @Override
        public String label() {
            return "value of " + key;
        }

        @Override
        public String toString() {
            return label();
        }
    }

    /** The identifier that a sub-machine's {@code terminal} state exits its parent with. */
    record Exit(@NonNull Enum<?> terminal) implements CheckedProperty {

        @Override
        public String label() {
            return "exit " + terminal.name();
        }

        @Override
        public String toString() {
            return label();
        }
    }

    /** Whether the recovery rule of {@code kind} lets the automatic chain go on. */
    record RecoveryContinues(@NonNull Class<? extends FailureKind> kind) implements CheckedProperty {

        @Override
        public String label() {
            return FixedProperty.RECOVERY_CONTINUES + " for " + kind.getName();
        }

        @Override
        public String toString() {
            return label();
        }
    }

    /** The response a probe was given for its call number {@code call}, the first being 1. */
    record ScriptedResponse(int call) implements CheckedProperty {

        @Override
        public String label() {
            return "scripted response for call " + call;
        }

        @Override
        public String toString() {
            return label();
        }
    }
}
