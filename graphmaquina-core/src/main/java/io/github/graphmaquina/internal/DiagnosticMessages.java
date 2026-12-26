package io.github.graphmaquina.internal;

import io.github.graphmaquina.name.MachineName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.List;
import java.util.stream.Collectors;
import lombok.NonNull;

/**
 * The messages of the diagnostics that several checks report, those of the DSL, of the outline validator and of the
 * annotation processor, each worded once, so that a finding reads the same whoever reports it. The messages about
 * throwable types are in {@link FailureTypes}, with their rule. Not part of the API.
 */
public final class DiagnosticMessages {

    /** SG102, before the key of an edge declared twice. */
    public static final String DUPLICATE_TRANSITION_PREFIX = "duplicate transition ";

    /** SG107, after what has a blank name. */
    public static final String BLANK_NAME_SUFFIX = " has a blank name";

    /** SG507, after the edge that declares recovery rules and no action. */
    public static final String RECOVERY_WITHOUT_ACTION_SUFFIX = " declares recover without an action";

    private DiagnosticMessages() { }

    /** SG102: the state declares a second policy. */
    public static String describeSecondPolicy(@NonNull StateName state) {
        return "the state " + state + " declares two policies";
    }

    /** SG102: the state rejects the identifier a second time. */
    public static String describeSecondRejection(@NonNull StateName state, @NonNull TransitionName transition) {
        return "the state " + state + " rejects " + transition + " twice";
    }

    /** SG103: the policy that {@code states} share has a blank reason. */
    public static String describeBlankPolicy(@NonNull List<StateName> states) {
        return "the policy of " + states.stream().map(StateName::value).collect(Collectors.joining(", "))
                + " has a blank reason";
    }

    /** SG103: the state rejects the identifier with a blank reason. */
    public static String describeBlankRejection(@NonNull StateName state, @NonNull TransitionName transition) {
        return "the rejection of " + transition + " in " + state + " has a blank reason";
    }

    /** SG403: the state declares a second watch. */
    public static String describeSecondWatch(@NonNull StateName state) {
        return "the state " + state + " declares two watches";
    }

    /** SG801, and the abort of a call that finds it: the child's terminal state selects no exit of its parent. */
    public static String describeMissingExit(@NonNull String terminalText, @NonNull String childText) {
        return "the terminal " + terminalText + " of " + childText + " has no exit";
    }

    /** SG804: the exit {@code exit} of a sub-machine is also {@code description}. */
    public static String describeClaimedExit(@NonNull TransitionName exit, @NonNull String description) {
        return exit + " is an exit of its sub-machine and cannot be " + description;
    }

    /** SG805: the machine holds itself, through the bindings that {@code pathText} lists. */
    public static String describeComposition(@NonNull MachineName machine, @NonNull String pathText) {
        return "the sub-machines of " + machine + " contain " + machine + " again: " + pathText + " -> " + machine;
    }
}
