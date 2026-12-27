package io.github.graphmaquina.fixtures;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.TransitionAction;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.dsl.GraphBuilder;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.ConditionName;
import io.github.graphmaquina.name.GuardName;
import io.github.graphmaquina.runtime.MachineRegistry;
import io.github.graphmaquina.runtime.StateMachines;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;

/**
 * The shared fixture of the graph semantics tests: a ticket machine with three states and a catalogue of six
 * identifiers, of which the base builder declares only two edges. Tests add the edges they need on top, which is
 * what makes absence, parallel edges and self-loops observable.
 */
public final class TicketMachineFixture {
    private TicketMachineFixture() { }

    /** States of the ticket machine. */
    public enum State { OPEN, REVIEW, DONE }

    /** Catalogue of transition identifiers; the base builder leaves most of them without an edge. */
    public enum Id { SUBMIT, APPROVE, AUTO_APPROVE, RETOUCH, FAIL, BACK }

    /** The names of the actions, guards and conditions that these tests declare, each with its type. */
    public static final class Names {
        private Names() { }

        public static final ActionName MANUAL = new ActionName("manual");
        public static final ActionName AUTO = new ActionName("auto");
        public static final ActionName SUBMIT = CallbackNames.SUBMIT;
        public static final ActionName APPROVE = new ActionName("approve");
        public static final ActionName TOUCH = new ActionName("touch");
        public static final ActionName RECOVER = new ActionName("recover");

        /** A guard that must not run, or that never lets a call through. */
        public static final GuardName NEVER_ADMITS = new GuardName("never");

        /** The condition of a rule that never matches. */
        public static final ConditionName NEVER_HOLDS = new ConditionName("never");
    }

    /** The entity: a mutable state plus the log its actions and hooks append to. */
    @AllArgsConstructor
    public static final class Ticket {
        public final int id;
        public State state;
        public final List<String> calls = new ArrayList<>();
    }

    public static final MachineKey<Ticket,State,Id> KEY =
        MachineKey.of(Ticket.class, State.class, Id.class);

    /** The reason OPEN gives for an identifier with no edge. */
    public static final String SUBMIT_FIRST = "submit first";

    /** The reason that a test rejects APPROVE from OPEN with, in place of the one of the state. */
    public static final String APPROVAL_REQUIRES_REVIEW = "approval requires review";

    /** The three states with their policies, and no edge yet. */
    public static GraphBuilder<Ticket,State,Id> states() {
        return StateGraph.define(KEY).initial(State.OPEN).terminal(State.DONE)
            .statePolicy(State.OPEN, SUBMIT_FIRST)
            .statePolicy(State.REVIEW, "review required");
    }

    /** {@link #states()} with SUBMIT to REVIEW, a plain move, and APPROVE to DONE, whose action logs MANUAL. */
    public static GraphBuilder<Ticket,State,Id> builder() {
        return states()
            .transition(Id.SUBMIT, State.OPEN, State.REVIEW).endTransition()
            .transition(Id.APPROVE, State.REVIEW, State.DONE)
                .action(Names.MANUAL, logging(Names.MANUAL))
                .endTransition();
    }

    /** An action that adds {@code name} to the calls of its ticket and succeeds. */
    public static TransitionAction<Ticket,State,Id> logging(ActionName name) {
        return (TransitionContext<Ticket,State,Id> ctx) -> {
            ctx.entity().calls.add(name.value());
            return ActionOutcome.ok();
        };
    }

    public static MachineRegistry registry(GraphDefinition<Ticket,State,Id> graph) {
        return MachineRegistry.builder().add(StateMachines.from(graph)
            .state(ticket -> ticket.state, (ticket, state) -> ticket.state = state)
            .identity(ticket -> ticket.id)).build();
    }
}
