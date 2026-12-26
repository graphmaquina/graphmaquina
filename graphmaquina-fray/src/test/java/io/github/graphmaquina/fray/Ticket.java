package io.github.graphmaquina.fray;

import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.dsl.TransitionBuilder;
import io.github.graphmaquina.runtime.StateMachines;
import java.util.function.UnaryOperator;
import lombok.Getter;

/**
 * The entity of the Fray tests and its machine of one edge, from OPEN to DONE. Its state is volatile because Fray
 * switches threads at volatile accesses and not at plain ones.
 */
@Getter
final class Ticket {

    /** The states of a ticket. */
    enum State { OPEN, DONE }

    /** The only transition of a ticket. */
    enum Move { FINISH }

    static final MachineKey<Ticket, State, Move> KEY = MachineKey.of(Ticket.class, State.class, Move.class);

    private volatile State state = State.OPEN;

    void setState(State state) { this.state = state; }

    static GraphDefinition<Ticket, State, Move> graph(UnaryOperator<TransitionBuilder<Ticket, State, Move>> edge) {
        return edge.apply(StateGraph.define(KEY).initial(State.OPEN).terminal(State.DONE)
                .statePolicy(State.OPEN, "only FINISH leaves OPEN")
                .transition(Move.FINISH, State.OPEN, State.DONE)).endTransition().build();
    }

    /** A machine whose waits no test reaches the end of, unless the edge sets a timeout of its own. */
    static StateMachines.Builder<Ticket, State, Move> machine(
            UnaryOperator<TransitionBuilder<Ticket, State, Move>> edge) {
        return StateMachines.from(graph(edge)).state((Ticket ticket) -> ticket.state, Ticket::setState)
                .asyncTimeout(Budget.DAY);
    }
}
