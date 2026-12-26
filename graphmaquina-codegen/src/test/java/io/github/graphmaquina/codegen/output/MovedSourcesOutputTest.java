package io.github.graphmaquina.codegen.output;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.GenerationRequest;
import io.github.graphmaquina.codegen.StateGraphCodegen;
import io.github.graphmaquina.codegen.name.CompilationId;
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
    private static final String REFERENCES = "fx/DocActionsRefs.java";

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
        StateGraphCodegen.generate(request("generated"));
    }

    @Test
    void refusesToOverwriteAFileOfTheNewOutputItNeverWrote() throws IOException {
        Path manual = byHand("moved");

        CodegenException refused =
                assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request("moved")));

        assertEquals(DiagnosticCode.SG603, refused.code());
        assertEquals("the generated type fx.DocActionsRefs would overwrite the unowned file " + manual,
                refused.getMessage());
        assertEquals(BY_HAND, Files.readString(manual));
    }

    @Test
    void keepsAFileOfTheNewOutputNamedLikeASourceItNoLongerGenerates() throws IOException {
        Path manual = byHand("moved");
        declare(EXPORTING_NOTHING);

        StateGraphCodegen.generate(request("moved"));

        assertEquals(BY_HAND, Files.readString(manual));
    }

    /** The sources left in the previous output are still the generator's own when the build goes back to it. */
    @Test
    void replacesItsOwnSourcesWhenTheOutputMovesBack() throws IOException {
        StateGraphCodegen.generate(request("moved"));
        Files.writeString(directory.resolve("generated").resolve(REFERENCES), "// stale\n");

        StateGraphCodegen.generate(request("generated"));

        assertEquals(Files.readString(directory.resolve("moved").resolve(REFERENCES)),
                Files.readString(directory.resolve("generated").resolve(REFERENCES)));
    }

    /** A refused move leaves the build able to go back to the output its sources stand in. */
    @Test
    void stillOwnsTheSourcesOfThePreviousOutputAfterARefusedMove() throws IOException {
        byHand("moved");
        assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request("moved")));
        declare(EXPORTING_NOTHING);

        StateGraphCodegen.generate(request("generated"));

        assertFalse(Files.exists(directory.resolve("generated").resolve(REFERENCES)));
    }

    /**
     * A publication into the new output that fails halfway, here because a directory stands where the package of a
     * source goes once the others are in place, owns what it wrote there.
     */
    @Test
    void ownsWhatAnInterruptedPublicationWroteInTheNewOutput() throws IOException {
        Path obstacle = Files.createDirectories(directory.resolve("moved/fx"));
        assertTrue(obstacle.toFile().setWritable(false));
        try {
            assertThrows(IOException.class, () -> StateGraphCodegen.generate(request("moved")));
        } finally {
            assertTrue(obstacle.toFile().setWritable(true));
        }
        Files.writeString(obstacle.resolve("DocActionsRefs.java"), "// half of a source");

        StateGraphCodegen.generate(request("moved"));

        assertEquals(Files.readString(directory.resolve("generated").resolve(REFERENCES)),
                Files.readString(directory.resolve("moved").resolve(REFERENCES)));
    }

    private void declare(String actions) {
        SourceFiles.write(directory.resolve("src"), Map.of("fx.DocActions", actions));
    }

    private Path byHand(String output) throws IOException {
        Path file = directory.resolve(output).resolve(REFERENCES);
        Files.createDirectories(file.getParent());
        return Files.writeString(file, BY_HAND);
    }

    /** The same compilation and work directory, with the generated sources under {@code output}. */
    private GenerationRequest request(String output) {
        return new GenerationRequest(directory, List.of(directory.resolve("src")), SourceFiles.classpath(),
                directory.resolve(output), directory.resolve("processor"), directory.resolve("classes"),
                directory.resolve("work"), new CompilationId("fx:test:main"));
    }
}
