package consumer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.tools.JavaFileObject;
import lombok.NonNull;

/**
 * The name of a top-level class that a test writes as source, after its package if it names one. Such a class exists
 * only in what the test compiles, so no {@link Class} stands for it here.
 */
record ClassName(@NonNull String value) {

    /** The file that javac expects the class in, without the directories of its package. */
    Path sourceFile() {
        return Path.of(value.substring(value.lastIndexOf('.') + 1) + JavaFileObject.Kind.SOURCE.extension);
    }

    /** Writes {@code source}, which declares the class, to its file in {@code directory}, and returns that file. */
    Path write(Path directory, CharSequence source) throws IOException {
        return Files.writeString(directory.resolve(sourceFile()), source);
    }

    @Override
    public String toString() {
        return value;
    }
}
