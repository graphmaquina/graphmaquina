package io.github.graphmaquina.fray;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.extension.ExtendWith;
import org.pastalab.fray.junit.junit5.FrayTestExtension;
import org.pastalab.fray.junit.junit5.annotations.FrayTest;

/** Bugs that Fray must find, one per way a library test can fail; {@link DetectorTest} runs them. */
@ExtendWith(FrayTestExtension.class)
class SeededBugs {

    @FrayTest
    void lostUpdate() throws InterruptedException {
        AtomicInteger counter = new AtomicInteger();
        Threads threads = new Threads();
        threads.execute(() -> counter.set(counter.get() + 1));
        threads.execute(() -> counter.set(counter.get() + 1));
        threads.join();
        assertEquals(2, counter.get());
    }

    @FrayTest
    void deadlock() throws InterruptedException {
        Object left = new Object();
        Object right = new Object();
        Threads threads = new Threads();
        threads.execute(() -> lockBoth(left, right));
        threads.execute(() -> lockBoth(right, left));
        threads.join();
    }

    @FrayTest
    void failureOnAnotherThread() throws InterruptedException {
        Threads threads = new Threads();
        threads.execute(() -> fail("seeded"));
        threads.join();
    }

    private static void lockBoth(Object first, Object second) {
        synchronized (first) {
            synchronized (second) {
                second.notifyAll();
            }
        }
    }
}
