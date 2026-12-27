package io.github.graphmaquina.internal;

import io.github.graphmaquina.name.MachineName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.List;
import lombok.NonNull;

/**
 * The messages of the diagnostics that several checks report, those of the DSL, of the outline validator and of the
 * annotation processor, each worded once, so that a finding reads the same whoever reports it. The messages about
 * throwable types are in {@link FailureTypes}, with their rule. Not part of the API.
 */
public final class DiagnosticMessages {

    private DiagnosticMessages() { }

    /** SG102: a second edge leaves {@code from} under the same identifier. */
    public static String describeDuplicateTransition(@NonNull StateName from, @NonNull TransitionName transition) {
        return "duplicate transition " + from + "/" + transition;
    }

    /** SG507: the edge declares recovery rules and no action. */
    public static String describeRecoveryWithoutAction(@NonNull StateName from, @NonNull TransitionName transition,
                                                       @NonNull StateName to) {
        return EdgeTexts.describe(from, transition, to) + " declares recover without an action";
    }

    /** SG102: the state declares a second policy. */
    public static String describeSecondPolicy(@NonNull StateName state) {
        return Subject.of(state) + " declares two policies";
    }

    /** SG102: the state rejects the identifier a second time. */
    public static String describeSecondRejection(@NonNull StateName state, @NonNull TransitionName transition) {
        return Subject.of(state) + " rejects " + transition + " twice";
    }

    /** SG103: the policy that {@code states} share has a blank reason. */
    public static String describeBlankPolicy(@NonNull List<StateName> states) {
        return Subject.policyOf(states).describeBlankReason();
    }

    /** SG103: the state rejects the identifier with a blank reason. */
    public static String describeBlankRejection(@NonNull StateName state, @NonNull TransitionName transition) {
        return Subject.rejectionOf(transition, state).describeBlankReason();
    }

    /** SG403: the state declares a second watch. */
    public static String describeSecondWatch(@NonNull StateName state) {
        return Subject.of(state) + " declares two watches";
    }

    /** SG801, and the abort of a call that finds it: the child's terminal state selects no exit of its parent. */
    public static String describeMissingExit(@NonNull StateName terminal, @NonNull MachineName child) {
        return describeTerminal(terminal, child) + " has no exit";
    }

    /** SG801: the child's terminal state selects more than one exit of its parent. */
    public static String describeRepeatedExit(@NonNull StateName terminal, @NonNull MachineName child) {
        return describeTerminal(terminal, child) + " has more than one exit";
    }

    private static String describeTerminal(StateName terminal, MachineName child) {
        return "the terminal " + terminal + " of " + child;
    }

    /** SG804: the exit {@code exit} of a sub-machine is also what a recovery rule of {@code edge} takes. */
    public static String describeExitRecovery(@NonNull TransitionName exit, @NonNull TransitionName edge) {
        return describeClaimedExit(exit, "a recovery of " + edge);
    }

    /** SG804: the exit {@code exit} of a sub-machine is also the {@code onFailure} of {@code edge}. */
    public static String describeExitFallback(@NonNull TransitionName exit, @NonNull TransitionName edge) {
        return describeClaimedExit(exit, "the onFailure of " + edge);
    }

    /** SG804: a rule of a watch also executes the exit {@code exit} of a sub-machine. */
    public static String describeExitWatch(@NonNull TransitionName exit) {
        return describeClaimedExit(exit, "executed by a watch rule");
    }

    /** SG804: the operation {@code operationText} names also executes the exit {@code exit} of a sub-machine. */
    public static String describeExitOperation(@NonNull TransitionName exit, @NonNull String operationText) {
        return describeClaimedExit(exit, "the operation " + operationText);
    }

    private static String describeClaimedExit(TransitionName exit, String claimText) {
        return exit + " is an exit of its sub-machine and cannot be " + claimText;
    }

    /** SG805: the machine holds itself, through the bindings that {@code pathText} lists. */
    public static String describeComposition(@NonNull MachineName machine, @NonNull String pathText) {
        return "the sub-machines of " + machine + " contain " + machine + " again: " + pathText + " -> " + machine;
    }
}
