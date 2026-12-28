package consumer;

import java.io.File;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** The jars and directories that a compilation or a child JVM of the tests sees, in the order they are searched. */
record ClassPath(List<Path> entries) {

    static ClassPath of(Path... entries) {
        return new ClassPath(List.of(entries));
    }

    /** Returns the class path of the jars and directories that hold {@code types}, each once. */
    static ClassPath holding(Class<?>... types) {
        return new ClassPath(Stream.of(types).map(ClassPath::locationOf).distinct().toList());
    }

    /** Returns the jar or the directory that this JVM read {@code type} from. */
    static Path locationOf(Class<?> type) {
        try {
            return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (URISyntaxException malformed) {
            throw new IllegalStateException("cannot locate " + type.getName(), malformed);
        }
    }

    /** Returns one that searches {@code directory} first and then these entries. */
    ClassPath after(Path directory) {
        return new ClassPath(Stream.concat(Stream.of(directory), entries.stream()).toList());
    }

    /** Returns the option that gives it to {@code javac} or {@code java}, and its value. */
    List<String> option() {
        return List.of("-classpath",
                entries.stream().map(Path::toString).collect(Collectors.joining(File.pathSeparator)));
    }
}
