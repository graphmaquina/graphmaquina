package io.github.graphmaquina.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.fray.Budget;
import io.github.graphmaquina.fray.Threads;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.extension.ExtendWith;
import org.pastalab.fray.core.command.SystemTimeDelegateType;
import org.pastalab.fray.junit.junit5.FrayTestExtension;
import org.pastalab.fray.junit.junit5.annotations.FrayTest;

/**
 * {@link Await} against the completion of the stage it waits for: no wait misses it, and the table of the stages whose
 * waits ended early never keeps one that completed. A deadline already spent makes a wait end at once, so that what
 * races is remembering the bridge and completing it. Every test runs on virtual time: without it Fray ends a timed
 * wait, spent or not, only once no other thread can run. No test interrupts a wait: Fray 0.9.3 loses an interrupt that reaches a timed
 * {@code CountDownLatch.await}, which returns true instead of throwing.
 */
@ExtendWith(FrayTestExtension.class)
class AwaitFrayTest {

    private static final String VALUE = "value";

    private final Await.Pending pending = new Await.Pending();
    private final CompletableFuture<String> stage = new CompletableFuture<>();
    private final Budget budget = new Budget();
    private final Threads threads = new Threads();

    @FrayTest(ignoreTimedBlock = false, systemTimeDelegateType = SystemTimeDelegateType.MOCK)
    void aCompletionAlwaysWakesItsWaits() throws InterruptedException {
        threads.execute(this::waitForValue);
        threads.execute(this::waitForValue);
        stage.complete(VALUE);
        threads.join();
        assertEquals(0, pending.size());
    }

    @FrayTest(ignoreTimedBlock = false, systemTimeDelegateType = SystemTimeDelegateType.MOCK)
    void aCompletedStageIsNeverLeftInTheTable() throws InterruptedException {
        threads.execute(this::giveUpOrTakeValue);
        threads.execute(this::giveUpOrTakeValue);
        stage.complete(VALUE);
        threads.join();
        assertEquals(0, pending.size());
    }

    @FrayTest(ignoreTimedBlock = false, systemTimeDelegateType = SystemTimeDelegateType.MOCK)
    void aWaitThatJoinsARememberedBridgeIsWoken() throws InterruptedException {
        threads.execute(this::giveUpOrTakeValue);
        threads.execute(this::waitForValue);
        stage.complete(VALUE);
        threads.join();
        assertEquals(0, pending.size());
    }

    private void waitForValue() {
        assertEquals(VALUE, Await.await(pending, stage, budget.deadline()));
        budget.assertNotSpent();
    }

    private void giveUpOrTakeValue() {
        try {
            assertEquals(VALUE, Await.await(pending, stage, System.nanoTime()));
        } catch (Await.Timeout spent) {
            // The other end this race may have.
        }
    }
}
