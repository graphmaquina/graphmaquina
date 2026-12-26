package io.github.graphmaquina.maven;

import java.io.IOException;
import java.nio.file.FileSystemLoopException;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * How the generator walks a source root it is handed whole, where that differs from what the scanner of the compiler
 * selects under it.
 */
final class GeneratorWalk {

    /**
     * The directories the generator's walk of a whole root leaves out that the scanner of the compiler leaves out with
     * everything inside them as well, since an exclude ending in {@code /**} names each: those of the version control
     * systems both lists name. Nothing below one is read on either side.
     */
    private static final Set<PathName> PRUNED_ALIKE = Stream.of("CVS", "SCCS", ".svn", ".bzr", ".hg", ".git")
        .map(PathName::new).collect(Collectors.toUnmodifiableSet());

    private GeneratorWalk() {
    }

    /**
     * Whether the generator, handed {@code root} whole, would walk it otherwise than the scanner of the compiler does:
     * whether javac compiles a source under it that the walk leaves out, one the scanner selects inside a directory
     * whose name a default exclude of Ant names, such as {@code old~} or {@code .gitignore}, or the walk would fail on
     * a directory it cannot list, which the scanner reads as an empty one. plexus-utils enters a directory such a name
     * names and leaves out only the files those patterns name, while the generator's walk, like Gradle's, leaves the
     * directory out with everything inside it; that walk opens every directory it reaches, such a one included. A
     * directory both leave out with everything inside it, such as {@code .git}, is not entered.
     *
     * @param root a source root of the compilation
     * @param patterns the includes and excludes of the compiler execution, which narrow no root
     * @return {@code true} if javac compiles such a source or the walk would fail on such a directory
     * @throws IOException if a directory fails while it is being listed
     */
    static boolean differs(Path root, SourcePatterns patterns) throws IOException {
        if (!Files.isDirectory(root)) {
            return false;
        }
        List<Path> differences = new ArrayList<>();
        Files.walkFileTree(root, EnumSet.of(FileVisitOption.FOLLOW_LINKS), Integer.MAX_VALUE,
            new SimpleFileVisitor<Path>() {

                @Override
                public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                    return !directory.equals(root)
                            && PRUNED_ALIKE.contains(new PathName(directory.getFileName().toString()))
                        ? FileVisitResult.SKIP_SUBTREE
                        : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                    if (!attributes.isRegularFile()
                            || !file.getFileName().toString().endsWith(SourcePath.JAVA_SUFFIX)) {
                        return FileVisitResult.CONTINUE;
                    }
                    List<PathName> names = names(root, file);
                    if (insideWhatTheWalkExcludes(names) && patterns.selects(SourcePath.of(names))) {
                        differences.add(file);
                        return FileVisitResult.TERMINATE;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException failure) {
                    if (failure instanceof FileSystemLoopException || insideWhatTheWalkExcludes(names(root, file))) {
                        return FileVisitResult.CONTINUE;
                    }
                    differences.add(file);
                    return FileVisitResult.TERMINATE;
                }
            });
        return !differences.isEmpty();
    }

    /** The names of the path from {@code root} to {@code path}; a single empty name for {@code root} itself. */
    private static List<PathName> names(Path root, Path path) {
        List<PathName> names = new ArrayList<>();
        for (Path name : root.relativize(path)) {
            names.add(new PathName(name.toString()));
        }
        return names;
    }

    /**
     * Whether the path of {@code names} lies inside a directory the generator's walk of a whole root leaves out:
     * whether one of the names before its last one is.
     */
    private static boolean insideWhatTheWalkExcludes(List<PathName> names) {
        return names.subList(0, names.size() - 1).stream().anyMatch(GeneratorWalk::walkExcludes);
    }

    /**
     * Whether the generator's walk of a whole root leaves out a directory named {@code directory}, with everything
     * inside it: whether a default exclude of Ant names it, as {@code ._*}, {@code *~}, {@code #*#}, {@code .#*},
     * {@code %*%} or one of {@link GeneratorContract#WALK_EXCLUDED_NAMES}.
     */
    private static boolean walkExcludes(PathName directory) {
        String name = directory.value();
        return name.startsWith("._")
            || GeneratorContract.WALK_EXCLUDED_NAMES.contains(directory)
            || name.endsWith("~")
            || (name.length() > 1 && name.startsWith("#") && name.endsWith("#"))
            || name.startsWith(".#")
            || (name.length() > 1 && name.startsWith("%") && name.endsWith("%"));
    }
}
