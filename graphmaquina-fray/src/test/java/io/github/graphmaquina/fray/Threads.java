package io.github.graphmaquina.fray;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * Runs each task on a platform thread of its own, since Fray does not schedule virtual threads, and joins them all.
 * What a task throws fails the Fray test. Only the thread of the test starts tasks and joins them.
 */
public final class Threads implements Executor {

    private final List<Thread> started = new ArrayList<>();

    @Override
    public void execute(Runnable task) {
        Thread thread = new Thread(task);
        started.add(thread);
        thread.start();
    }

    public void join() throws InterruptedException {
        for (Thread thread : started) {
            thread.join();
        }
    }
}
