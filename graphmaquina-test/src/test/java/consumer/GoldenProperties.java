package consumer;

import io.github.graphmaquina.test.snapshot.GoldenOptions;
import java.nio.file.Path;
import java.util.Optional;

/**
 * The two system properties that configure the goldens, for a test that changes them. Closing it puts back the values
 * they had when it was made. The test has to hold the lock of the system properties meanwhile.
 */
final class GoldenProperties implements AutoCloseable {

    /** A value the update property refuses. */
    static final String NEITHER_TRUE_NOR_FALSE = "yes";

    /** A value of the root that no path can have. */
    static final String NOT_A_PATH = "bad" + (char) 0 + "root";

    private final Optional<String> previousUpdate =
            Optional.ofNullable(System.getProperty(GoldenOptions.UPDATE_PROPERTY));
    private final Optional<String> previousRoot =
            Optional.ofNullable(System.getProperty(GoldenOptions.ROOT_PROPERTY));

    void update(boolean update) {
        updateSpelled(String.valueOf(update));
    }

    /** Sets a value that need not be {@code true} or {@code false}. */
    void updateSpelled(String spelling) {
        System.setProperty(GoldenOptions.UPDATE_PROPERTY, spelling);
    }

    void clearUpdate() {
        System.clearProperty(GoldenOptions.UPDATE_PROPERTY);
    }

    void root(Path root) {
        rootSpelled(root.toString());
    }

    /** Sets a value that need not be a path. */
    void rootSpelled(String spelling) {
        System.setProperty(GoldenOptions.ROOT_PROPERTY, spelling);
    }

    void clearRoot() {
        System.clearProperty(GoldenOptions.ROOT_PROPERTY);
    }

    @Override
    public void close() {
        restore(GoldenOptions.UPDATE_PROPERTY, previousUpdate);
        restore(GoldenOptions.ROOT_PROPERTY, previousRoot);
    }

    private static void restore(String property, Optional<String> previous) {
        previous.ifPresentOrElse((String value) -> System.setProperty(property, value),
                () -> System.clearProperty(property));
    }
}
