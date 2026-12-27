package io.github.graphmaquina.fixtures;

import io.github.graphmaquina.fixtures.RecoveryFixtures.TicketChange;
import io.github.graphmaquina.fixtures.RecoveryFixtures.TicketState;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;

/**
 * The names of the publication machine of {@link RecoveryFixtures} that tests look up, each made from its constant: a
 * test that gives a transition for a state, or a name the machine lacks, does not compile.
 */
public final class PublicationNames {

    public static final StateName READY = StateName.of(TicketState.READY);
    public static final StateName RETRY_PENDING = StateName.of(TicketState.RETRY_PENDING);
    public static final StateName INTEGRATION_FAILED = StateName.of(TicketState.INTEGRATION_FAILED);

    public static final TransitionName PUBLISH = TransitionName.of(TicketChange.PUBLISH);
    public static final TransitionName SCHEDULE_RETRY = TransitionName.of(TicketChange.SCHEDULE_RETRY);
    public static final TransitionName RECORD_REJECTION = TransitionName.of(TicketChange.RECORD_REJECTION);

    private PublicationNames() { }
}
