package io.github.graphmaquina.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.name.MachineName;
import io.github.graphmaquina.name.StateName;
import org.junit.jupiter.api.Test;

/** How the library prints a state of a machine: alike for a machine known by its key and for one known by its name. */
class EdgeTextsTest {

    private record Ticket() { }

    /** Its constants print as something else, which no message may show. */
    private enum Status {
        OPEN;

        @Override
        public String toString() {
            return "printed";
        }
    }

    private enum Move { CLOSE }

    @Test
    void aStateFollowsTheKeyOfItsMachineByItsConstantName() {
        assertEquals("Ticket/Status.OPEN",
                EdgeTexts.describeState(MachineKey.of(Ticket.class, Status.class, Move.class), Status.OPEN));
    }

    @Test
    void aStateNameFollowsTheNameOfItsMachine() {
        assertEquals("Tickets.OPEN", EdgeTexts.describeState(new MachineName("Tickets"), StateName.of(Status.OPEN)));
    }
}
