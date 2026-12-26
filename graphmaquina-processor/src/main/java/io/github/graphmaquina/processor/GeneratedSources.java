package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.GenerationFiles;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.TypeName;
import java.io.IOException;
import java.io.Writer;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import javax.annotation.processing.Filer;
import javax.annotation.processing.RoundEnvironment;
import javax.lang.model.element.Element;
import javax.tools.JavaFileObject;
import lombok.RequiredArgsConstructor;

/**
 * Writes the sources this processor generates: the companions, and the one that gets another round out of javac, which
 * starts one only after a processor generated a file. A companion written in the last round comes too late for the
 * imports, the fields and the signatures that name it, which javac resolves as that round starts. The source that asks
 * for a round has no type, so javac compiles nothing from it, and that round, which starts by reading it, deletes it
 * with the folders it leaves empty.
 */
@RequiredArgsConstructor
final class GeneratedSources {

    private final Filer filer;
    private Optional<JavaFileObject> asked = Optional.empty();
    private int rounds;

    /** Writes {@code source}, the source of the type {@code qualifiedName}, generated for {@code origin}. */
    void write(TypeName qualifiedName, String source, Element origin) throws IOException {
        try (Writer writer = filer.createSourceFile(qualifiedName.value(), origin).openWriter()) {
            writer.write(source);
        }
    }

    /** Asks for a round after this one. */
    void askForRound() {
        rounds++;
        try {
            JavaFileObject source = filer.createSourceFile(
                    GenerationFiles.CARRIER_PACKAGE.type(new SimpleName("Round" + rounds)).value());
            source.openWriter().close();
            asked = Optional.of(source);
        } catch (IOException refused) {
            // Without the file, whether there is another round is up to javac: this one may be the last before it ends.
        }
    }

    /**
     * Whether {@code round} started only because this asked for it: no processor generated a type in the round before.
     */
    boolean idle(RoundEnvironment round) {
        boolean idle = asked.isPresent() && round.getRootElements().isEmpty();
        asked.ifPresent(GeneratedSources::delete);
        asked = Optional.empty();
        return idle;
    }

    private static void delete(JavaFileObject source) {
        try {
            Path deleted = Path.of(source.toUri());
            Files.deleteIfExists(deleted);
            for (SimpleName folder : GenerationFiles.CARRIER_PACKAGE.segments()) {
                deleted = deleted.getParent();
                Files.delete(deleted);
            }
        } catch (IOException | IllegalArgumentException | FileSystemNotFoundException | SecurityException kept) {
            // A folder that holds something else stays. So may the file, as one a file manager keeps in memory does: it
            // declares nothing, so it changes nothing.
        }
    }
}
