package io.github.graphmaquina.internal;

import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.CallbackName;
import io.github.graphmaquina.name.ConditionName;
import io.github.graphmaquina.name.GuardName;
import io.github.graphmaquina.name.HookName;
import io.github.graphmaquina.name.MachineName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.List;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/**
 * What a message of the library is about, in the words that name it: a callback, a machine, a graph, what a graph
 * declares for a state, or a work of the engine. Only the types of those things make one, so no message can name a
 * guard as an action. It is built for a refusal or a failure alone, never on the plain path of a call. Not part of the
 * API.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class Subject {

    /** What the engine, or an accessor it calls, was doing when something was thrown. */
    @RequiredArgsConstructor
    public enum Work {
        /** Reading the identity or the state of the entity a call is about. */
        READING_ENTITY("reading the entity"),
        /** Reading the automatic edges of a state. */
        READING_AUTOMATIC_EDGES("reading the automatic edges"),
        /** Evaluating the watch of a state. */
        WATCHING("the watch"),
        /** Writing a state through a machine's setter. */
        SETTING("a setter"),
        /** What a commit does before its first setter. */
        PREPARING_COMMIT("preparing the commit");

        private final String description;
    }

    private final String text;

    /** {@code the action <name>}, and so for the other kinds of callback. */
    public static Subject of(@NonNull CallbackName callback) {
        return new Subject(switch (callback) {
            case ActionName action -> "the action " + action;
            case ConditionName condition -> "the condition " + condition;
            case GuardName guard -> "the guard " + guard;
            case HookName hook -> "the hook " + hook;
        });
    }

    /** {@code the machine <key>}. */
    public static Subject of(@NonNull MachineKey<?, ?, ?> machine) {
        return new Subject("the machine " + machine);
    }

    /** The words of {@code work}. */
    public static Subject of(@NonNull Work work) {
        return new Subject(work.description);
    }

    /** {@code the state <STATE>}. */
    public static Subject of(@NonNull StateName state) {
        return new Subject("the state " + state);
    }

    /** {@code the <member> of <machine>.<STATE>}. */
    public static Subject of(@NonNull StateMember member, @NonNull MachineKey<?, ?, ?> machine,
                             @NonNull Enum<?> state) {
        return of(member, EdgeTexts.nameOf(machine), StateName.of(state));
    }

    /** The same for a machine and a state known by their names alone. */
    public static Subject of(@NonNull StateMember member, @NonNull MachineName machine, @NonNull StateName state) {
        return of(member, EdgeTexts.describeState(machine, state));
    }

    /** {@code the <member> of <STATE>}, for a message about a graph it already names. */
    public static Subject of(@NonNull StateMember member, @NonNull StateName state) {
        return of(member, state.value());
    }

    private static Subject of(StateMember member, String stateText) {
        return new Subject(member.label + stateText);
    }

    /** {@code the policy of <states>}: the one that all of {@code states} declare. */
    public static Subject policyOf(@NonNull List<StateName> states) {
        return new Subject("the policy of "
                + states.stream().map(StateName::value).collect(Collectors.joining(", ")));
    }

    /** {@code the rejection of <ID> in <STATE>}. */
    public static Subject rejectionOf(@NonNull TransitionName transition, @NonNull StateName state) {
        return new Subject("the rejection of " + transition + " in " + state);
    }

    /** {@code FROM -ID-> TO}, as {@link EdgeTexts} prints an edge. */
    public static Subject ofEdge(@NonNull Enum<?> from, @NonNull Enum<?> transition, @NonNull Enum<?> to) {
        return new Subject(EdgeTexts.describe(from, transition, to));
    }

    /** {@code the graph <key>}. */
    public static Subject graphOf(@NonNull MachineKey<?, ?, ?> machine) {
        return new Subject("the graph " + machine);
    }

    /** {@code the context of <key>}: what a guard or an action of the machine receives. */
    public static Subject contextOf(@NonNull MachineKey<?, ?, ?> machine) {
        return new Subject("the context of " + machine);
    }

    /** {@code the state of <key>}: what the state getter of the machine answers. */
    public static Subject stateOf(@NonNull MachineKey<?, ?, ?> machine) {
        return stateOf(machine.toString());
    }

    /** {@code the state of <key>#<id>}: the one of a single entity, printed as {@link Texts#showEntity} does. */
    public static Subject stateOf(@NonNull MachineKey<?, ?, ?> machine, @NonNull Object id) {
        return stateOf(Texts.showEntity(machine, id));
    }

    private static Subject stateOf(String ownerText) {
        return new Subject("the state of " + ownerText);
    }

    /** {@code the flow of the hook <name>}: what a post-commit hook receives. */
    public static Subject flowOf(@NonNull HookName hook) {
        return new Subject("the flow of " + of(hook));
    }

    /** {@code identity of <key>}: the identity function the machine declares. */
    public static Subject identityOf(@NonNull MachineKey<?, ?, ?> machine) {
        return new Subject("identity of " + machine);
    }

    /** {@code automaticChain() of the definition of <key>}. */
    public static Subject automaticChainOf(@NonNull MachineKey<?, ?, ?> machine) {
        return new Subject("automaticChain() of the definition of " + machine);
    }

    /** Refuses the null that this returned. */
    public String describeNull() {
        return text + " returned null";
    }

    /** Refuses the null that this asynchronous callback returned in place of a stage. */
    public String describeNullStage() {
        return text + " returned a null stage";
    }

    /** Says that this threw {@code cause}, printed as {@link Texts#show} does. */
    public String describeThrown(@NonNull Throwable cause) {
        return text + " threw " + Texts.show(cause);
    }

    /** Refuses the blank reason that this gives. */
    public String describeBlankReason() {
        return text + " has a blank reason";
    }

    /** The words alone. */
    @Override
    public String toString() {
        return text;
    }
}
