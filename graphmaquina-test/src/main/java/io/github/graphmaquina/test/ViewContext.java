package io.github.graphmaquina.test;

import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.OutcomeStatus;
import io.github.graphmaquina.internal.EdgeTexts;
import io.github.graphmaquina.test.internal.LabelStyle;
import lombok.NonNull;

/**
 * Where a failed assertion stands: the view whose expectation was not met, named by the way that led to it, such as
 * {@code outcome} or {@code reactions[0].outcome (applied)}. It is a type so that an assertion helper cannot hand it to
 * {@link GraphAssertionError} in the place of the property, and so that every view opened from another one extends its
 * name by the same rules. Any text names a view, so only a null one is refused.
 */
public record ViewContext(@NonNull String value) {

    /** The view of a {@code part} the test handed in itself, which no other view opened, by its name in words. */
    static ViewContext root(ViewPart part) {
        return new ViewContext(LabelStyle.WORDS.label(part));
    }

    /** The view of an outcome handed in directly, once it is known to report {@code status}. */
    static ViewContext ofOutcome(OutcomeStatus status) {
        return new ViewContext(LabelStyle.WORDS.label(status) + " " + ViewPart.OUTCOME);
    }

    /** The element at {@code index} of the list this context names. */
    ViewContext at(int index) {
        return new ViewContext(value + "[" + index + "]");
    }

    /** What this view opens under the name of {@code part}. */
    ViewContext part(ViewPart part) {
        return new ViewContext(value + "." + part);
    }

    /** This view of an outcome, once it is known to report {@code status}. */
    ViewContext narrowed(OutcomeStatus status) {
        return new ViewContext(value + " (" + LabelStyle.WORDS.label(status) + ")");
    }

    /** The elements of the list this context names that belong to the machine of {@code key}. */
    ViewContext forMachine(MachineKey<?, ?, ?> key) {
        return new ViewContext(value + " for " + key);
    }

    /** What this view says about one state or one identifier. */
    ViewContext about(Enum<?> constant) {
        return new ViewContext(value + " " + constant.name());
    }

    /** The edge keyed by an origin and an identifier. */
    ViewContext edge(Enum<?> from, Enum<?> transition) {
        return new ViewContext(value + " " + EdgeTexts.describeKey(from, transition));
    }

    /** The paths from one state to another. */
    ViewContext route(Enum<?> from, Enum<?> to) {
        return new ViewContext(value + " " + from.name() + " -> " + to.name());
    }

    /** The automatic edges that leave {@code state}. */
    ViewContext automaticFrom(Enum<?> state) {
        return new ViewContext(value + " " + state.name() + " automatic");
    }

    /** The rejection policy of {@code state}. */
    ViewContext policy(Enum<?> state) {
        return new ViewContext(value + " policy " + state.name());
    }

    /** The watch declared on {@code state}. */
    ViewContext watch(Enum<?> state) {
        return new ViewContext(value + " watch " + state.name());
    }

    /** The sub-machine bound to {@code state}. */
    ViewContext submachine(Enum<?> state) {
        return new ViewContext(value + " submachine " + state.name());
    }

    /** The reachability graph of the definition this context names. */
    ViewContext topology() {
        return new ViewContext(value + " topology");
    }

    @Override
    public String toString() {
        return value;
    }
}
