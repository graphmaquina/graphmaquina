package io.github.graphmaquina.error;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.graphmaquina.api.MachineKey;
import java.time.DayOfWeek;
import java.time.Month;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** An entity of a cascade path: what it prints with an identity and without one. */
class CascadeStepTest {

    private static final MachineKey<String, DayOfWeek, Month> KEY =
            new MachineKey<>(String.class, DayOfWeek.class, Month.class);

    @Test
    void aStepPrintsItsMachineAndItsIdentityOrItsMachineAlone() {
        CascadeStep named = new CascadeStep(KEY, Optional.of("o1"));
        CascadeStep bare = new CascadeStep(KEY, Optional.empty());
        assertEquals("String/DayOfWeek#o1", named.toString());
        assertEquals("String/DayOfWeek#", new CascadeStep(KEY, Optional.of("")).toString());
        assertEquals("String/DayOfWeek", bare.toString());
        assertEquals("String/DayOfWeek#o1 \u2192 String/DayOfWeek", CascadeStep.joinRoute(List.of(named, bare)));
    }

    @Test
    void aStepRefusesNull() {
        assertThrows(NullPointerException.class, () -> new CascadeStep(null, Optional.empty()));
        assertThrows(NullPointerException.class, () -> new CascadeStep(KEY, null));
    }
}
