package consumer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * The child JVMs that the published-artifact tests start and wait for. They run on the JDK that runs the tests, and
 * whatever happened during the wait, no child is left running, and a cleanup that fails does not hide why the wait
 * failed.
 */
final class ChildProcesses {

    /** The JDK that runs the tests. */
    private static final String JDK = System.getProperty("java.home");

    /** What the tests set in the environment of a child, by its name there. */
    private enum Variable { JAVA_HOME }

    private ChildProcesses() { }

    /** Prepares a JVM that sees {@code classPath} alone and runs {@code mainClass} with {@code arguments}. */
    static ProcessBuilder jvm(ClassPath classPath, ClassName mainClass, Path... arguments) {
        List<String> command = new ArrayList<>();
        command.add(Path.of(JDK, "bin", "java").toString());
        command.addAll(classPath.option());
        command.add(mainClass.value());
        Stream.of(arguments).map(Path::toString).forEach(command::add);
        return new ProcessBuilder(command);
    }

    /** Makes the Gradle build that {@code builder} starts run on the JDK of the tests. */
    static void useTheJdkOfTheTests(ProcessBuilder builder) {
        builder.environment().put(Variable.JAVA_HOME.name(), JDK);
    }

    /**
     * Runs in the {@code finally} of a test that waited for {@code process}. Forcibly stops the child if it is still
     * alive and waits up to ten seconds for it to be reaped, raising an {@link AssertionError} with
     * {@code stillAliveMessage} when it is not. A {@link RuntimeException} or {@link Error} of this cleanup is added
     * as suppressed to {@code originalFailure} when the test already failed, and thrown otherwise.
     */
    static void reap(Process process, Optional<Throwable> originalFailure, String stillAliveMessage) {
        try {
            destroyAndAwait(process, stillAliveMessage);
        } catch (RuntimeException | Error cleanupFailure) {
            if (originalFailure.isEmpty()) {
                throw cleanupFailure;
            }
            originalFailure.get().addSuppressed(cleanupFailure);
        }
    }

    private static void destroyAndAwait(Process process, String stillAliveMessage) {
        if (process.isAlive()) {
            process.destroyForcibly();
            if (!awaitReaped(process)) {
                throw new AssertionError(stillAliveMessage);
            }
        }
    }

    /** Waits up to ten seconds for the process to end; an interruption on the way is restored once the wait is over. */
    private static boolean awaitReaped(Process process) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        boolean reaped = false;
        boolean cleanupInterrupted = false;
        while (!reaped) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                break;
            }
            try {
                reaped = process.waitFor(remaining, TimeUnit.NANOSECONDS);
            } catch (InterruptedException interrupted) {
                cleanupInterrupted = true;
            }
        }
        if (cleanupInterrupted) {
            Thread.currentThread().interrupt();
        }
        return reaped;
    }
}
