package io.github.graphmaquina.test.fixtures;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.dsl.GraphBuilder;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.runtime.MachineRegistry;
import io.github.graphmaquina.runtime.StateMachines;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;

/**
 * The fixture of {@code GraphContractTest}: a ticket machine with three states and a catalogue of six
 * identifiers, of which {@link #builder()} declares only two edges. It returns the builder unbuilt, so a test can
 * add the edges it needs before building; until it does, four identifiers have no edge and absence stays
 * observable.
 */
public final class TicketGraphFixture {
    private TicketGraphFixture() { }

    /** States of the ticket machine. */
    public enum State { OPEN, REVIEW, DONE }

    /** Catalogue of transition identifiers; the base builder leaves most of them without an edge. */
    public enum Id { SUBMIT, APPROVE, AUTO_APPROVE, RETOUCH, FAIL, BACK }

    /**
     * The entity: a mutable state plus the log its actions append to; the base builder's action adds
     * its own name, {@code manual}.
     */
    @AllArgsConstructor
    public static final class Ticket {
        public final int id;
        public State state;
        public final List<String> calls = new ArrayList<>();
    }

    public static final MachineKey<Ticket,State,Id> KEY =
        MachineKey.of(Ticket.class, State.class, Id.class);
    private static final ActionName MANUAL = new ActionName("manual");
    public static GraphBuilder<Ticket,State,Id> builder() {
        return StateGraph.define(KEY).initial(State.OPEN).terminal(State.DONE)
            .statePolicy(State.OPEN, Policy.SUBMIT_FIRST.text())
            .statePolicy(State.REVIEW, "review required")
            .transition(Id.SUBMIT, State.OPEN, State.REVIEW).endTransition()
            .transition(Id.APPROVE, State.REVIEW, State.DONE)
                .action(MANUAL,
                        ctx -> { ctx.entity().calls.add(MANUAL.value()); return ActionOutcome.ok(); })
                .endTransition();
    }
    public static MachineRegistry registry(GraphDefinition<Ticket,State,Id> graph) {
        return MachineRegistry.builder().add(StateMachines.from(graph)
            .state(ticket -> ticket.state, (ticket, state) -> ticket.state = state)
            .identity(ticket -> ticket.id)).build();
    }
}
