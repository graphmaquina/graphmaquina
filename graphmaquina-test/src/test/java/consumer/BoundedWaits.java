package consumer;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The waits that the tests of the controlled asynchronous fixtures share. Each gives up after two seconds with an
 * {@link AssertionError} that says what never happened, instead of hanging the build. The constants are what those
 * tests say when a wait or an expectation of theirs fails.
 */
final class BoundedWaits {

    /** Said of a wait that was interrupted and lost the interrupt. */
    static final String KEEPS_THE_INTERRUPT = "the wait must leave the interrupt flag set";

    /** Said of the two side effects of a test that holds the first one back. */
    static final String FIRST_NOT_ENTERED = "first side effect was not entered";
    static final String FIRST_NOT_RELEASED = "first side effect was not released";

    static final String ACTION_NOT_ENTERED = "the action was not entered";
    static final String GUARD_NOT_ENTERED = "the guard was not entered";
    static final String SIDE_EFFECT_NOT_RELEASED = "the side effect was not released";
    static final String FIRST_ENTERED_IS_LISTED_FIRST = "the invocation that entered first is listed first";
    static final String HANDED_OUT_LIST_DOES_NOT_GROW = "a list already handed out does not grow";
    static final String STAGE_OF_THE_ERROR_IS_SETTLED = "the stage of a hook that threw an Error is settled";

    private BoundedWaits() { }

    /** Waits until the thread sits in a timed wait, which is where a blocked {@code awaitInvocation} is. */
    static void awaitBlocked(Thread thread) {
        long start = System.nanoTime();
        while (thread.getState() != Thread.State.TIMED_WAITING) {
            if (System.nanoTime() - start > TimeUnit.SECONDS.toNanos(2)) {
                throw new AssertionError("the waiter never blocked, it is " + thread.getState());
            }
            Thread.onSpinWait();
        }
    }

    /** Waits for the latch to open and fails with {@code timeoutMessage} if it has not within two seconds. */
    static void awaitLatch(CountDownLatch latch, String timeoutMessage) {
        try {
            if (!latch.await(2, TimeUnit.SECONDS)) {
                throw new AssertionError(timeoutMessage);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("test thread interrupted while waiting on a latch", interrupted);
        }
    }
}
