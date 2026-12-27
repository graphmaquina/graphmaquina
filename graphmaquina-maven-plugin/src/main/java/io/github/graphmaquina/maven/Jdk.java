package io.github.graphmaquina.maven;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The JDK a {@code java} or {@code javac} executable belongs to: how this plugin tells that the generator and
 * javac run on the same JDK, and which Java release a JDK declares.
 *
 * <p>An executable is found the way the process that runs it is found: a bare name on the {@code PATH}, any other
 * relative path against the project directory, where both the generator and a forked javac are started. On
 * Windows, a path whose file name has no extension and that names no file stands for the {@code .exe} beside it,
 * which is what the process start runs there. Symbolic links are followed to the launcher they lead to, so a link
 * such as {@code /usr/bin/java} is attributed to the JDK it runs. The home of that JDK is the directory above the
 * {@code bin} directory of the launcher.</p>
 */
final class Jdk {

    /** The lowest Java feature release the generator runs on, and the vocabulary it emits compiles at. */
    static final int MINIMUM_RELEASE = 21;

    /** Whether this plugin runs on Windows, where the process start runs {@code java.exe} for {@code java}. */
    static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");

    /** The feature release at the start of a {@code JAVA_VERSION}, past the {@code 1.} of Java 8 and earlier. */
    private static final Pattern FEATURE = Pattern.compile("^(?:1\\.)?(\\d{1,9})");

    /** What this reads of a system and of a JDK, each constant named as they spell it. */
    private enum Variable {
        /** Of the environment: the directories a bare name is looked for in. */
        PATH,
        /** Of the {@code release} file of a JDK: its version. */
        JAVA_VERSION
    }

    private Jdk() {
    }

    /** The home of the JDK, or of the runtime, whose JVM runs Maven. */
    static Path running() {
        return Path.of(System.getProperty("java.home"));
    }

    /**
     * The launcher {@code executable} names, as the process that runs it would find it.
     *
     * @param executable a path or a bare name, as the build configures it
     * @param directory the directory the process is started in
     * @return the launcher, as its real path when it exists
     */
    static Path launcher(Executable executable, Path directory) {
        return launcher(executable, directory, WINDOWS);
    }

    /**
     * The launcher {@code executable} names, as the process that runs it would find it on Windows when
     * {@code windows} is {@code true}, and on any other system when it is {@code false}.
     *
     * @param executable a path or a bare name, as the build configures it
     * @param directory the directory the process is started in
     * @param windows whether to find it as Windows finds it
     * @return the launcher, as its real path when it exists
     */
    static Path launcher(Executable executable, Path directory, boolean windows) {
        Path path = Path.of(executable.value());
        Path found = path.isAbsolute() || path.getNameCount() > 1
            ? directory.resolve(path)
            : onPath(executable, directory, windows).orElse(directory.resolve(path));
        Path name = found.getFileName();
        if (windows && name != null && name.toString().indexOf('.') < 0 && !Files.isRegularFile(found)) {
            Path exe = found.resolveSibling(new Executable(name.toString()).onWindows().value());
            if (Files.isRegularFile(exe)) {
                found = exe;
            }
        }
        try {
            return found.toRealPath();
        } catch (IOException absent) {
            return found.toAbsolutePath().normalize();
        }
    }

    /**
     * The home of the JDK {@code executable} belongs to: the directory above the {@code bin} directory of its
     * launcher.
     *
     * @param executable a path or a bare name, as the build configures it
     * @param directory the directory the process is started in
     * @return the home of that JDK
     */
    static Path home(Executable executable, Path directory) {
        Path launcher = launcher(executable, directory);
        Path bin = launcher.getParent();
        return bin == null || bin.getParent() == null ? launcher : bin.getParent();
    }

    /**
     * The Java feature release the {@code release} file of a JDK home declares as its {@code JAVA_VERSION}.
     *
     * @param home the home of a JDK
     * @return the feature release, {@code 0} when the home declares none this plugin can read
     */
    static int release(Path home) {
        Properties release = new Properties();
        try (Reader reader = Files.newBufferedReader(home.resolve("release"), StandardCharsets.UTF_8)) {
            release.load(reader);
        } catch (IOException | IllegalArgumentException unreadable) {
            return 0;
        }
        String version = release.getProperty(Variable.JAVA_VERSION.name(), "");
        Matcher feature = FEATURE.matcher(version.replace("\"", "").strip());
        return feature.find() ? Integer.parseInt(feature.group(1)) : 0;
    }

    /**
     * Whether two JDK homes are the same directory, compared by path when one of them does not exist.
     *
     * @param one the home of one JDK
     * @param other the home of the other
     * @return {@code true} if both are the same JDK
     */
    static boolean same(Path one, Path other) {
        try {
            return Files.isSameFile(one, other);
        } catch (IOException unreadable) {
            return one.toAbsolutePath().normalize().equals(other.toAbsolutePath().normalize());
        }
    }

    /**
     * The file a process start finds for the bare name {@code executable}: the first one in the entries of the
     * {@code PATH}, taken in order, one that is no valid path skipped. On Windows that is a regular file of that name
     * or of that name and {@code .exe}, an empty entry skipped. On any other system it is an executable file of that
     * name, an entry that is empty or relative taken from {@code directory}, where the process starts.
     */
    private static Optional<Path> onPath(Executable executable, Path directory, boolean windows) {
        String search = System.getenv(Variable.PATH.name());
        if (search == null) {
            return Optional.empty();
        }
        for (String entry : search.split(File.pathSeparator, -1)) {
            for (Executable candidate : windows ? List.of(executable, executable.onWindows()) : List.of(executable)) {
                try {
                    Path file = directory.resolve(entry).resolve(candidate.value());
                    if (Files.isRegularFile(file) && (windows ? !entry.isEmpty() : Files.isExecutable(file))) {
                        return Optional.of(file);
                    }
                } catch (InvalidPathException unusable) {
                    // An entry the operating system could not search either.
                }
            }
        }
        return Optional.empty();
    }
}
