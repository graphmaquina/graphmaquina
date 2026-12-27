package io.github.graphmaquina.codegen.name;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import lombok.NonNull;

/**
 * Where a file stands below a root that the context names, such as a source root or the class output, with forward
 * slashes: {@code pay/Orders$Line.class}. It is no {@link Path}, whose order and equality depend on the platform: paths
 * are listed in the order of their texts. An inventory may claim a path that is absolute, that leads out of its root or
 * that no {@link Path} can spell, so none of that is refused here but by whoever reads the inventory.
 */
public record RelativePath(@NonNull String value) implements Comparable<RelativePath> {

    /** {@code path}, a relative one, with forward slashes. */
    public static RelativePath of(@NonNull Path path) {
        return new RelativePath(ForwardSlashes.text(path));
    }

    /** The path of the file {@code directory} holds under {@code fileName}, its directory being that of a package. */
    public static RelativePath of(@NonNull PackageName directory, @NonNull Path fileName) {
        return new RelativePath(prefix(directory) + fileName);
    }

    private static String prefix(PackageName directory) {
        return directory.isUnnamed() ? "" : directory.value().replace('.', '/') + '/';
    }

    /**
     * The file this path names below {@code root}, resolved segment by segment, whatever separator the system uses, so
     * that a path that starts with a slash still lands below {@code root}.
     *
     * @throws InvalidPathException if no path can spell this one
     */
    public Path under(@NonNull Path root) {
        Path resolved = root;
        for (String segment : value.split("/")) {
            if (!segment.isEmpty()) {
                resolved = resolved.resolve(segment);
            }
        }
        return resolved;
    }

    /**
     * This path as the system reads its text, below nothing.
     *
     * @throws InvalidPathException if no path can spell this one
     */
    public Path toPath() {
        return Path.of(value);
    }

    /** The name of the file alone, what follows the last slash. */
    public RelativePath fileName() {
        return new RelativePath(value.substring(value.lastIndexOf('/') + 1));
    }

    /** Whether {@code other} stands in the directory this one stands in, spelled the same. */
    public boolean isBeside(@NonNull RelativePath other) {
        return directory().equals(other.directory());
    }

    /** The directories of this path with the last slash, empty when it has none. */
    private String directory() {
        return value.substring(0, value.lastIndexOf('/') + 1);
    }

    /** Whether the file stands below the directory of {@code packageName}, a named package. */
    public boolean isBelow(@NonNull PackageName packageName) {
        return value.startsWith(prefix(packageName));
    }

    /** Whether the name of the file is a name followed by the suffix of {@code kind}. */
    public boolean isA(@NonNull FileKind kind) {
        String fileName = fileName().value;
        String suffix = kind.toString();
        return fileName.endsWith(suffix) && fileName.length() > suffix.length();
    }

    /** Whether the name of the file is {@code T.class} or {@code T$….class}, {@code topLevel} being {@code T}. */
    public boolean isClassFileOf(@NonNull SimpleName topLevel) {
        String fileName = fileName().value;
        return fileName.equals(topLevel.value() + FileKind.CLASS_FILE)
                || isA(FileKind.CLASS_FILE) && fileName.startsWith(topLevel.value() + '$');
    }

    /** The canonical name of the top-level type this path, one of a Java source, is named after. */
    public TypeName type() {
        return new TypeName(value.substring(0, value.length() - FileKind.JAVA_SOURCE.toString().length())
                .replace('/', '.'));
    }

    /** This path as {@link FoldedName} compares it. */
    public FoldedName folded() {
        return FoldedName.of(value);
    }

    @Override
    public int compareTo(RelativePath other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
