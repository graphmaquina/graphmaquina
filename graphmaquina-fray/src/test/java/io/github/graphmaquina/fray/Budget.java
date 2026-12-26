package io.github.graphmaquina.fray;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;

/**
 * A day to wait, counted from the start of the test, that no wait should use up. A lost wakeup does not hang a test:
 * once nothing else can run Fray ends every timed wait, and the code that waited reads its condition again and goes on
 * as if it had been woken. Only Fray's virtual clock tells, since it jumps to the end of that wait, so a test that
 * checks its budget must run on virtual time.
 */
public final class Budget {

    static final Duration DAY = Duration.ofDays(1);

    private final long start = System.nanoTime();

    /** The end of the day, as a {@code System.nanoTime()}. */
    public long deadline() { return start + DAY.toNanos(); }

    /** Compares with half a day because Fray rounds the end of a wait down to a millisecond. */
    public void assertNotSpent() {
        assertTrue(System.nanoTime() - start < DAY.toNanos() / 2, "a wait ended by its budget, not by a wakeup");
    }
}
