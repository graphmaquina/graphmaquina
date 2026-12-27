package io.github.graphmaquina.codegen.output;

import io.github.graphmaquina.codegen.internal.Subject;
import io.github.graphmaquina.codegen.name.FileKind;
import io.github.graphmaquina.codegen.name.FoldedName;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import lombok.NonNull;

/**
 * Tells which volumes do not tell names apart by case, as {@link FoldedName} compares them. The generator and the
 * annotation processor both refuse two names a volume would take for one file, where that volume holds their files, and
 * only there.
 */
public final class CaseFolding {

    /** Names the output of the generated sources, before its directory. */
    public static final String SOURCE_OUTPUT_PREFIX = Subject.Place.GENERATED_SOURCES.describe() + " ";

    /** Names the output of the classes, before its directory. */
    public static final String CLASS_OUTPUT_PREFIX = Subject.Place.CLASS_OUTPUT.describe() + " ";

    private CaseFolding() {
    }

    /**
     * Ends the refusal of two names that differ only in case: the volume of {@code outputText}, which names an output
     * and its directory, does not tell the files of the two apart.
     */
    public static String describeBlindVolume(@NonNull String outputText) {
        return describeVolume(outputText) + "files apart";
    }

    /** The same for two types whose class files javac writes into {@code classesOutput}. */
    static String describeBlindClassOutput(Path classesOutput) {
        return describeVolume(Subject.Place.CLASS_OUTPUT.describe(classesOutput)) + FileKind.CLASS_FILE.description()
            + "s apart";
    }

    /** Opens both, up to what the volume of {@code outputText} does not tell apart. */
    private static String describeVolume(String outputText) {
        return ", and the volume of " + outputText + " does not tell their ";
    }

    /** Says of two names, already written, that they would take one file in {@code directory}, on such a volume. */
    public static String describeSharedFile(@NonNull Path directory) {
        return " would take one file in " + directory + ", whose volume " + describeBlindness();
    }

    /** Says of a file, already named, that its volume is blind. */
    static String describeBlindVolume() {
        return " on a volume that " + describeBlindness();
    }

    private static String describeBlindness() {
        return "does not tell names apart by case";
    }

    /**
     * Ends the refusal of two names, already written, that differ only in case, whose files stand in {@code output},
     * the directory {@code directory}, on a volume that does not tell them apart.
     */
    public static String describeFoldedNames(@NonNull Subject.Place output, @NonNull Path directory) {
        return describeFolded(describeBlindVolume(output.describe(directory)));
    }

    /** The same for two types whose class files javac writes into {@code classesOutput}. */
    static String describeFoldedClasses(Path classesOutput) {
        return describeFolded(describeBlindClassOutput(classesOutput));
    }

    private static String describeFolded(String volumeDescription) {
        return " differ only in case" + volumeDescription;
    }

    /**
     * Whether the volume of {@code directory} does not tell names apart by case. The directory, or while it does not
     * exist the nearest directory above it that does, is looked up under its own name with one letter in the other
     * case, going further up while a name has no letter that has another case; the volume does not tell names apart
     * when that lookup finds the very same directory. The directory asked is therefore the one that holds the
     * directory looked up: the parent of {@code directory}, or of the existing ancestor looked up instead.
     *
     * @throws IOException if a directory looked up cannot be examined
     */
    public static boolean folds(Path directory) throws IOException {
        Path probed = directory.toAbsolutePath().normalize();
        while (probed != null) {
            Path name = probed.getFileName();
            if (name != null && Files.exists(probed)) {
                Optional<Path> otherCase = otherCase(name);
                if (otherCase.isPresent()) {
                    Path other = probed.resolveSibling(otherCase.get());
                    return Files.exists(other) && Files.isSameFile(other, probed);
                }
            }
            probed = probed.getParent();
        }
        return false;
    }

    /** {@code fileName}, a name alone, with its first letter that has another case in that case; empty when no letter has one. */
    private static Optional<Path> otherCase(Path fileName) {
        String name = fileName.toString();
        for (int index = 0; index < name.length(); index++) {
            char letter = name.charAt(index);
            char other = Character.isUpperCase(letter) ? Character.toLowerCase(letter) : Character.toUpperCase(letter);
            if (other != letter) {
                return Optional.of(fileName.resolveSibling(
                        name.substring(0, index) + other + name.substring(index + 1)));
            }
        }
        return Optional.empty();
    }
}
