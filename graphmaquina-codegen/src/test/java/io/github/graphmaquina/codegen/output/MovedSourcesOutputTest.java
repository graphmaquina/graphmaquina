package io.github.graphmaquina.codegen.output;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.GenerationRequest;
import io.github.graphmaquina.codegen.StateGraphCodegen;
import io.github.graphmaquina.codegen.fixture.Folder;
import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.source.SourceFiles;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies which files the generator takes for its own once a build moves the generated source output without a clean:
 * the manifests list the sources by their path below that output, and a file of another directory that happens to
 * stand at one of those paths is somebody else's.
 */
class MovedSourcesOutputTest {

    private static final String BY_HAND = "// written by hand\n";

    /** The host of an action, and the same class once it exports nothing. */
    private static final String EXPORTING = """
            package fx;
            import io.github.graphmaquina.annotation.GraphAction;
            public class DocActions {
                @GraphAction
                public String publish(String doc) { return doc; }
            }
            """;
    private static final String EXPORTING_NOTHING = "package fx;\npublic class DocActions { }\n";

    @TempDir
    Path directory;

    @BeforeEach
    void generate() throws IOException {
        declare(EXPORTING);
        StateGraphCodegen.generate(request(previous()));
    }

    @Test
    void refusesToOverwriteAFileOfTheNewOutputItNeverWrote() throws IOException {
        Path manual = byHand();

        CodegenException refused =
                assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request(moved())));

        assertEquals(DiagnosticCode.SG603, refused.code());
        assertEquals("the generated type fx.DocActionsRefs would overwrite the unowned file " + manual,
                refused.getMessage());
        assertEquals(BY_HAND, Files.readString(manual));
    }

    @Test
    void keepsAFileOfTheNewOutputNamedLikeASourceItNoLongerGenerates() throws IOException {
        Path manual = byHand();
        declare(EXPORTING_NOTHING);

        StateGraphCodegen.generate(request(moved()));

        assertEquals(BY_HAND, Files.readString(manual));
    }

    /** The sources left in the previous output are still the generator's own when the build goes back to it. */
    @Test
    void replacesItsOwnSourcesWhenTheOutputMovesBack() throws IOException {
        StateGraphCodegen.generate(request(moved()));
        Files.writeString(references(previous()), "// stale\n");

        StateGraphCodegen.generate(request(previous()));

        assertEquals(Files.readString(references(moved())),
                Files.readString(references(previous())));
    }

    /** A refused move leaves the build able to go back to the output its sources stand in. */
    @Test
    void stillOwnsTheSourcesOfThePreviousOutputAfterARefusedMove() throws IOException {
        byHand();
        assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request(moved())));
        declare(EXPORTING_NOTHING);

        StateGraphCodegen.generate(request(previous()));

        assertFalse(Files.exists(references(previous())));
    }

    /**
     * A publication into the new output that fails halfway, here because a directory stands where the package of a
     * source goes once the others are in place, owns what it wrote there.
     */
    @Test
    void ownsWhatAnInterruptedPublicationWroteInTheNewOutput() throws IOException {
        Path obstacle = Files.createDirectories(references(moved()).getParent());
        assertTrue(obstacle.toFile().setWritable(false));
        try {
            assertThrows(IOException.class, () -> StateGraphCodegen.generate(request(moved())));
        } finally {
            assertTrue(obstacle.toFile().setWritable(true));
        }
        Files.writeString(references(moved()), "// half of a source");

        StateGraphCodegen.generate(request(moved()));

        assertEquals(Files.readString(references(previous())),
                Files.readString(references(moved())));
    }

    private void declare(String actions) {
        SourceFiles.write(Folder.SRC.in(directory), Map.of(Fx.DOC_ACTIONS, actions));
    }

    /** The output the sources are first generated into. */
    private Path previous() {
        return Folder.GENERATED.in(directory);
    }

    /** The output the build moves the generated sources to. */
    private Path moved() {
        return directory.resolve("moved");
    }

    /** The references of the host of the action, below {@code output}. */
    private static Path references(Path output) {
        return SourceFiles.source(output, Fx.DOC_ACTIONS_REFS);
    }

    /** Writes by hand, in the output the build moves to, a file named like the references. */
    private Path byHand() throws IOException {
        Path file = references(moved());
        Files.createDirectories(file.getParent());
        return Files.writeString(file, BY_HAND);
    }

    /** The same compilation and work directory, with the generated sources under {@code output}. */
    private GenerationRequest request(Path output) {
        return new GenerationRequest(directory, List.of(Folder.SRC.in(directory)), SourceFiles.classpath(),
                output, Folder.PROCESSOR.in(directory), Folder.CLASSES.in(directory),
                Folder.WORK.in(directory), Fx.COMPILATION);
    }
}
