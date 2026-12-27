package io.github.graphmaquina.codegen.manifest;

import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.GenerationFiles;
import io.github.graphmaquina.codegen.model.GraphDescriptor;
import io.github.graphmaquina.codegen.model.MachineParameter;
import io.github.graphmaquina.codegen.model.SymbolDescriptor;
import io.github.graphmaquina.codegen.name.BinaryName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.name.UriScheme;
import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.ProviderNotFoundException;
import java.util.List;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/**
 * Answers, for a type javac read from a class file, which classpath entry carries it and whether the export index of
 * that entry lists it, so that a use of a type whose dependency lost its index, or carries a stale one, is reported as
 * that index rather than as a symbol or a machine the author got wrong.
 *
 * <p>A producer publishes {@code META-INF/graphmaquina/exports.json} beside its classes, and the generator reads the
 * index of every classpath entry but the compilation's own class output. A jar or a directory of classes that lost its
 * index, as an assembly step that drops {@code META-INF/graphmaquina} leaves it, still carries the types that index
 * listed, and no index a compilation reads lists them. So does one whose index is stale, or another build's, as an
 * assembly step that overwrites {@code META-INF/graphmaquina} leaves it: that index does not list every type the
 * classes beside it carry. The generator and the processor ask the same question here, each about the types it
 * resolves.</p>
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class PublishedEntries {

    /** What a diagnostic about a missing or stale index asks for. */
    public static final String REMEDY = ": package the index the producer's StateGraph build publishes with its"
            + " classes, or rebuild the producer through the complete lifecycle";

    /**
     * What a diagnostic about a type that a dependency's class file names, but this compilation's classpath does not
     * declare, asks for: that type may live in another artifact this classpath leaves out, or the producer's own
     * artifact may have lost it.
     */
    public static final String MISSING_TYPE_REMEDY = ": add the dependency that declares that type to this"
            + " compilation's classpath, or rebuild the producer through the complete lifecycle if its own artifact"
            + " should carry it";

    /**
     * The classpath entry javac read the class file at {@code classFile} from, absolute and normalized: the jar that
     * holds it, or the directory the path of that class file, which {@code binaryName} spells, is relative to. Empty
     * for a file that is not kept at a path of the default file system, or not where {@code binaryName} places it.
     *
     * @param classFile the URI javac gives the class file of a type
     * @param binaryName the binary name of that type, such as {@code pay.Outer$Inner}
     * @return that jar or directory of classes, or empty
     */
    public static Optional<Path> entry(@NonNull URI classFile, @NonNull BinaryName binaryName) {
        try {
            if (UriScheme.JAR.isOf(classFile)) {
                String location = classFile.getRawSchemeSpecificPart();
                int separator = location.indexOf("!/");
                if (separator < 0) {
                    return Optional.empty();
                }
                // The jar file system leaves a character that is not ASCII unescaped in the jar's path, which
                // Path.of(URI) refuses; the ASCII form of the URI escapes it.
                URI archive = URI.create(URI.create(location.substring(0, separator)).toASCIIString());
                return Optional.of(Path.of(archive).toAbsolutePath().normalize());
            }
            if (!UriScheme.FILE.isOf(classFile)) {
                return Optional.empty();
            }
            Path file = Path.of(classFile).toAbsolutePath().normalize();
            Path relative = binaryName.classFile().toPath();
            if (!file.endsWith(relative)) {
                return Optional.empty();
            }
            Optional<Path> root = Optional.of(file);
            for (int segment = 0; segment < relative.getNameCount(); segment++) {
                root = root.map(Path::getParent);
            }
            return root;
        } catch (IllegalArgumentException | FileSystemNotFoundException | SecurityException unreadable) {
            return Optional.empty();
        }
    }

    /**
     * Whether {@code first} and {@code second} locate one file, which only their paths tell when one is missing: how a
     * classpath entry is told apart from the class output of a compilation, whose index no compilation reads as a
     * dependency's.
     *
     * @param first a path, such as a classpath entry
     * @param second another path, such as a class output
     * @return whether both locate one file
     */
    public static boolean sameFile(@NonNull Path first, @NonNull Path second) {
        try {
            return Files.isSameFile(first, second);
        } catch (IOException | SecurityException unreadable) {
            return first.equals(second);
        }
    }

    /**
     * What a diagnostic says after naming {@code name}, which {@code entry}, a directory of classes or a jar,
     * carries, when the export index of {@code entry} is missing or does not list it: that entry, what its index
     * lacks and {@link #REMEDY}. Empty when it lists it, and when that cannot be told.
     *
     * @param entry the jar or directory of classes that carries {@code name}
     * @param name the canonical name of a machine or the qualified name of a symbol
     * @return the rest of the diagnostic, or empty
     */
    public static Optional<String> unlistedReason(@NonNull Path entry, @NonNull TypeName name) {
        if (Files.isDirectory(entry)) {
            return unlistedReason(entry, GenerationFiles.PUBLISHED_INDEX.under(entry), name);
        }
        if (!Files.isRegularFile(entry)) {
            return Optional.empty();
        }
        try (FileSystem archive = FileSystems.newFileSystem(entry)) {
            return unlistedReason(entry, archive.getPath(GenerationFiles.PUBLISHED_INDEX.value()), name);
        } catch (IOException | ProviderNotFoundException unreadable) {
            return Optional.empty();
        }
    }

    /**
     * The same, for the index {@code entry} carries at {@code index}, read with the codec the generator reads it
     * with: an index there lists {@code name} when one of its machines or one of its symbols is named so.
     */
    private static Optional<String> unlistedReason(Path entry, Path index, TypeName name) {
        if (!Files.isRegularFile(index)) {
            return Optional.of(describeEntry(entry) + "which carries no export index "
                    + GenerationFiles.PUBLISHED_INDEX + ", so no index this compilation reads lists it" + REMEDY);
        }
        ExportIndex published;
        try {
            published = ManifestCodec.readExports(index);
        } catch (IOException | CodegenException unreadable) {
            return Optional.empty();
        }
        boolean listed = published.model().graphs().stream()
                .anyMatch((GraphDescriptor graph) -> graph.facade().equals(name))
                || published.model().symbols().stream()
                        .anyMatch((SymbolDescriptor symbol) -> symbol.qualifiedName().equals(name));
        return listed ? Optional.empty()
                : Optional.of(staleIndexReason(entry, "does not list it, so that index is stale or another build's"));
    }

    /**
     * What a diagnostic says after naming a machine or a symbol that {@code entry}, a directory of classes or a jar,
     * carries, when the export index of {@code entry} is stale about it in the way {@code stalenessDescription} words:
     * that entry, its index, {@code stalenessDescription} and {@link #REMEDY}.
     *
     * @param entry the jar or directory of classes whose export index is stale
     * @param stalenessDescription what that index says, or fails to say, that the classes beside it contradict
     * @return the rest of the diagnostic
     */
    public static String staleIndexReason(@NonNull Path entry, @NonNull String stalenessDescription) {
        return describeEntry(entry) + "whose export index " + GenerationFiles.PUBLISHED_INDEX + " "
                + stalenessDescription + REMEDY;
    }

    /**
     * What a diagnostic says after naming a machine that {@code entry} carries, when this compilation's classpath does
     * not declare a type that the class file of the machine names: that entry, {@code missingDescription} and
     * {@link #MISSING_TYPE_REMEDY}.
     *
     * @param entry the jar or directory of classes that carries the machine
     * @param missingDescription what names the type and says that the classpath lacks it
     * @return the rest of the diagnostic
     */
    public static String missingTypeReason(@NonNull Path entry, @NonNull String missingDescription) {
        return describeEntry(entry) + "but " + missingDescription + MISSING_TYPE_REMEDY;
    }

    /** Says after a name that {@code entry} carries what it names; what is wrong with that entry follows. */
    private static String describeEntry(Path entry) {
        return " comes from " + entry + ", ";
    }

    /**
     * What a diagnostic says of an index that gives the enum {@code type}, which a machine passes for
     * {@code parameter}, constants that are not the ones it declares.
     *
     * @param <N> the name of a constant of the enum, printed as its bare text
     * @param type the canonical name of the enum
     * @param parameter the parameter of {@code Machine} the enum is passed for
     * @param claimed the constants the index gives it
     * @param declared the constants it declares
     * @return what the index says that the enum contradicts
     */
    public static <N> String staleConstantsDescription(@NonNull TypeName type, @NonNull MachineParameter parameter,
            @NonNull List<N> claimed, @NonNull List<N> declared) {
        return "gives " + type + " the " + parameter + "s " + claimed + ", but that enum now declares " + declared;
    }
}
