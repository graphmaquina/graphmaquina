package io.github.graphmaquina.codegen.manifest;

import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.GenerationFiles;
import io.github.graphmaquina.codegen.ToolVersion;
import io.github.graphmaquina.codegen.internal.Subject;
import io.github.graphmaquina.codegen.model.GraphDescriptor;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.ProviderNotFoundException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.NonNull;

/**
 * Reads the published export index of every classpath entry that carries one.
 *
 * <p>A producer publishes {@code META-INF/graphmaquina/exports.json} beside its classes, in a jar or in a directory
 * of class files, and this class aggregates those indexes for one compilation. Only the published name is read:
 * the {@code pending-exports.json} a processor writes during its own compilation belongs to that run and is
 * promoted by its build, never consumed here. An entry that carries an index of another schema or of another tool
 * version is refused rather than interpreted with the wrong rules, and so is a machine that the indexes of two
 * different entries describe, as two copies or two versions of one producer do: only the machine's facade name is
 * compared, and no rule here says which description is current.</p>
 */
public final class DependencyExports {

    private DependencyExports() {
    }

    /**
     * The indexes published on {@code classpath}, each with its entry made absolute and normalized, ordered by
     * {@code compilationId}. An entry that the classpath lists again, in any spelling of the same path, is read
     * once. An entry that does not exist, that is neither a directory nor a regular file, or that holds no
     * published index carries nothing and is skipped, and so is a regular file that does not open as an archive,
     * unless its name ends in {@code .jar} or {@code .zip}: such a file cannot be read.
     *
     * @throws CodegenException {@code SG602} if an entry carries an index this tool cannot read or that another
     *     tool version wrote, naming that entry, or if the indexes of two different entries describe one machine,
     *     naming both in classpath order
     * @throws IOException if an entry exists but cannot be read, naming that entry
     */
    public static List<PublishedIndex> read(@NonNull List<Path> classpath) throws IOException {
        ToolVersion toolVersion = ToolVersion.current();
        List<PublishedIndex> indexes = new ArrayList<>();
        Set<Path> visited = new HashSet<>();
        Map<TypeName, Path> describedBy = new HashMap<>();
        for (Path listed : classpath) {
            Path entry = listed.toAbsolutePath().normalize();
            if (!visited.add(entry)) {
                continue;
            }
            Optional<ExportIndex> index = published(entry);
            if (index.isPresent()) {
                ExportIndex current = compatible(index.get(), entry, toolVersion);
                refuseSecondDescription(current, entry, describedBy);
                indexes.add(new PublishedIndex(entry, current));
            }
        }
        indexes.sort(Comparator.comparing((PublishedIndex published) -> published.index().compilationId()));
        return List.copyOf(indexes);
    }

    /**
     * The index {@code entry}, an absolute and normalized classpath entry, publishes, as it is: not checked against
     * this tool's version or the other entries. Empty for an entry that {@link #read(List)} skips.
     *
     * @throws CodegenException {@code SG602} if the entry carries an index this tool cannot read, naming the entry
     * @throws IOException if the entry exists but cannot be read, naming the entry
     */
    public static Optional<ExportIndex> published(@NonNull Path entry) throws IOException {
        try {
            return read(entry);
        } catch (IOException failure) {
            throw new IOException("cannot read the classpath entry " + entry, failure);
        }
    }

    private static Optional<ExportIndex> read(Path entry) throws IOException {
        if (Files.isDirectory(entry)) {
            Path published = GenerationFiles.PUBLISHED_INDEX.under(entry);
            return Files.isRegularFile(published) ? Optional.of(readIndex(published, entry)) : Optional.empty();
        }
        if (!Files.isRegularFile(entry)) {
            return Optional.empty();
        }
        try (FileSystem archive = FileSystems.newFileSystem(entry)) {
            Path published = archive.getPath(GenerationFiles.PUBLISHED_INDEX.value());
            return Files.isRegularFile(published)
                ? Optional.of(readIndex(published, entry))
                : Optional.empty();
        } catch (ProviderNotFoundException notAnArchive) {
            return Optional.empty();
        }
    }

    /** Reads one index, reporting a codec failure against the classpath entry the caller knows. */
    private static ExportIndex readIndex(Path published, Path entry) throws IOException {
        try {
            return ManifestCodec.readExports(published);
        } catch (CodegenException failure) {
            throw new CodegenException(DiagnosticCode.SG602,
                describeIndex(entry) + " cannot be read: " + failure.getMessage());
        }
    }

    /** The index {@code entry} publishes, as a refusal of it names it. */
    private static String describeIndex(Path entry) {
        return "the StateGraph export index published by " + entry;
    }

    private static ExportIndex compatible(ExportIndex index, Path entry, ToolVersion toolVersion) {
        if (!index.toolVersion().equals(toolVersion)) {
            throw new CodegenException(DiagnosticCode.SG602, describeIndex(entry)
                + " was " + index.toolVersion().describeAsWriterFor(toolVersion));
        }
        return index;
    }

    /** Records {@code entry} as the describer of each machine of {@code index}, refusing one that another entry has. */
    private static void refuseSecondDescription(ExportIndex index, Path entry, Map<TypeName, Path> describedBy) {
        for (GraphDescriptor graph : index.model().graphs()) {
            Path first = describedBy.computeIfAbsent(graph.facade(), (TypeName facade) -> entry);
            if (!first.equals(entry)) {
                throw new CodegenException(DiagnosticCode.SG602, Subject.Type.MACHINE.describe(graph.facade())
                    + " is described by the export indexes of " + first + " and " + entry
                    + ": keep one artifact of its producer on the classpath");
            }
        }
    }
}
