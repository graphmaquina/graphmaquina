package io.github.graphmaquina.maven;

import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the names of the directories for which {@link GeneratorWalk} answers that the generator's walk of a whole root
 * misses a source javac compiles. A name it did not know would lose the sources inside that directory without a word.
 */
class GeneratorWalkTest {

    /** The patterns of an execution that declares none, which narrow no root. */
    private static final SourcePatterns NO_PATTERNS = new SourcePatterns(List.of(), List.of(), '/');

    @Test
    void aSourceTheCompilerSelectsInsideADirectoryTheGeneratorLeavesOutIsADifference(@TempDir Path directory)
            throws IOException {
        for (String name : List.of(".cvsignore", "vssver.scc", ".gitattributes", ".gitignore", ".gitmodules",
                ".hgignore", ".hgsub", ".hgsubstate", ".hgtags", ".bzrignore", ".DS_Store", "._fx", "fx~", "#fx#",
                ".#fx", "%fx%")) {
            assertTrue(GeneratorWalk.differs(rootWithASourceIn(directory, name), NO_PATTERNS), name);
        }
    }

    @Test
    void aDirectoryBothReadOrNeitherReadsIsNoDifference(@TempDir Path directory) throws IOException {
        for (String name : Stream.concat(Stream.of("fx", "cvs", "#", "%", ".gitkeep"),
                PlexusScanner.VERSION_CONTROL.stream()).toList()) {
            assertFalse(GeneratorWalk.differs(rootWithASourceIn(directory, name), NO_PATTERNS), name);
        }
        assertFalse(GeneratorWalk.differs(directory.resolve("absent"), NO_PATTERNS));
    }

    /** A source root of its own whose only source lies in a directory named {@code name}. */
    private static Path rootWithASourceIn(Path directory, String name) throws IOException {
        Path root = Files.createTempDirectory(directory, "root");
        Files.writeString(Files.createDirectories(root.resolve("p").resolve(name)).resolve("Source.java"), "");
        return root;
    }
}
