package io.github.graphmaquina.fixtures;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What the tests that read the whole checkout take for a module of the build. */
class RepositoryTest {

    @Test
    void aFolderWithoutABuildScriptIsNoModule(@TempDir Path root) throws IOException {
        Path module = root.resolve("module");
        Path production = Files.createDirectories(module.resolve(Repository.PRODUCTION));
        Files.createFile(module.resolve(Repository.BUILD_SCRIPT));
        Files.createDirectories(root.resolve("benchmarks").resolve(Repository.PRODUCTION));

        assertEquals(List.of(production), Repository.modules(root, Repository.PRODUCTION));
        assertEquals(List.of(), Repository.modules(root, Repository.TESTS));
    }
}
