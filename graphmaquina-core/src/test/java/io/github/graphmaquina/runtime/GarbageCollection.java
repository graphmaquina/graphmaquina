package io.github.graphmaquina.runtime;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.lang.ref.WeakReference;

/** How the retention tests of this package ask the JVM to collect what nothing holds any more. */
final class GarbageCollection {

    private GarbageCollection() { }

    /** Whether {@code weak} is cleared within twenty collections. */
    static boolean collected(WeakReference<?> weak) throws InterruptedException {
        for (int attempt = 0; attempt < 20; attempt++) {
            System.gc();
            if (weak.get() == null) {
                return true;
            }
            Thread.sleep(20);
        }
        return false;
    }

    /** Skips the test on a JVM whose System.gc() does not collect an unreachable value. */
    static void assumeCollectingJvm() throws InterruptedException {
        WeakReference<Object> control = new WeakReference<>(new byte[8_000_000]);
        assumeTrue(collected(control), "this JVM does not collect an unreachable value on System.gc()");
    }
}
