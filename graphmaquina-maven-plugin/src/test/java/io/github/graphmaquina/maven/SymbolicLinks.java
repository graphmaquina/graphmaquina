package io.github.graphmaquina.maven;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assumptions;

/** Creates the symbolic links of the tests that are aborted where such links cannot be created. */
final class SymbolicLinks {

    private SymbolicLinks() {
    }

    /** Creates {@code link} pointing at {@code target}, or aborts the test that asked for it, as an assumption. */
    static void createOrAbort(Path link, Path target) throws IOException {
        try {
            Files.createSymbolicLink(link, target);
        } catch (UnsupportedOperationException | FileSystemException unsupported) {
            Assumptions.abort("symbolic links cannot be created here: " + unsupported);
        }
    }
}
