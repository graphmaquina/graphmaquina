package io.github.graphmaquina.codegen.export;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.annotation.internal.SymbolKind;
import io.github.graphmaquina.codegen.CommandLine;
import io.github.graphmaquina.codegen.ExportListRequest;
import io.github.graphmaquina.codegen.ToolVersion;
import io.github.graphmaquina.codegen.fixture.Folder;
import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.fixture.OutputFile;
import io.github.graphmaquina.codegen.manifest.ExportIndex;
import io.github.graphmaquina.codegen.manifest.ManifestCodec;
import io.github.graphmaquina.codegen.model.GenerationModel;
import io.github.graphmaquina.codegen.model.GraphDescriptor;
import io.github.graphmaquina.codegen.model.SourceLocation;
import io.github.graphmaquina.codegen.model.SymbolDescriptor;
import io.github.graphmaquina.codegen.name.CompilationId;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SourcePath;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.source.ProducerJars;
import io.github.graphmaquina.codegen.source.SourceFiles;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The report of the export indexes a classpath carries: for each entry that publishes one, in classpath order, its
 * location, the tool version that wrote it, its machines and its symbols, then each reason {@code SG602} would refuse
 * it in a compilation: another tool version, an index that cannot be read, or a machine an earlier entry describes.
 */
class ExportIndexReportTest {

    /** The line that says which version of the tool wrote an index, for the one that runs the tests. */
    private static final String THIS_TOOL = "  tool version: " + ToolVersion.current();

    @TempDir
    Path directory;

    /** The index of the machine {@code facade}, of package {@code fx}, and of the guards {@code symbols}. */
    private static ExportIndex index(ToolVersion toolVersion, TypeName facade, List<TypeName> symbols) {
        SimpleName name = facade.simpleName();
        TypeName guards = new TypeName("fx." + name + "Guards");
        GraphDescriptor graph = new GraphDescriptor(facade, Fx.PACKAGE,
                new RenderedType("fx.Document"), new TypeName("fx." + name + "Status"), List.of(Fx.DRAFT),
                new TypeName("fx." + name + "Event"), List.of(Fx.PUBLISH), List.of(),
                new SourceLocation(SourcePath.of(SourceFiles.source(Folder.SRC.in(Path.of("")), facade)), 1, 1));
        List<SymbolDescriptor> described = symbols.stream().map((TypeName symbol) ->
                new SymbolDescriptor(symbol, guards,
                new MemberName("ready"), Set.of(SymbolKind.GUARD), List.of(), Optional.empty(),
                new SourceLocation(SourcePath.of(SourceFiles.source(Folder.SRC.in(Path.of("")), guards)), 1, 1)))
                .toList();
        return new ExportIndex(2, toolVersion, new CompilationId("io.github.graphmaquina:"
                + name.value().toLowerCase() + ":main"), new GenerationModel(List.of(graph), described),
                List.of(new TypeName(facade + "Graph.Transition")));
    }

    /** The line that opens the report of the index {@code entry} publishes. */
    private static String indexOf(Path entry) {
        return "graphmaquina export index: " + entry.toAbsolutePath().normalize();
    }

    /** The start of the line that says why a compilation would refuse an index. */
    private static String refusedAs(String reason) {
        return "  refused by " + DiagnosticCode.SG602.name() + ": " + reason;
    }

    @Test
    void reportsEachIndexWithItsToolVersionMachinesAndSymbols() throws IOException {
        Path docs = ProducerJars.archived(directory.resolve("docs.jar"), OutputFile.PUBLISHED_INDEX,
                index(ToolVersion.current(), Fx.DOCS, List.of(new TypeName("fx.DocsGuardsRefs.Ready"))));
        Path orders = ProducerJars.published(directory.resolve("orders"), OutputFile.PUBLISHED_INDEX,
                index(ToolVersion.current(), Fx.ORDERS, List.of()));

        List<String> report = ExportIndexReport.lines(List.of(docs, directory.resolve("absent"), orders));

        assertEquals(List.of(
                indexOf(docs),
                THIS_TOOL,
                "  machines: fx.Docs",
                "  symbols: fx.DocsGuardsRefs.Ready",
                indexOf(orders),
                THIS_TOOL,
                "  machines: fx.Orders",
                "  symbols: none"), report);
    }

    @Test
    void theCommandPrintsTheReportOfTheClasspathItsRequestNames() throws IOException {
        Path orders = ProducerJars.published(directory.resolve("orders"), OutputFile.PUBLISHED_INDEX,
                index(ToolVersion.current(), Fx.ORDERS, List.of()));
        Path request = directory.resolve("list-exports-request.json");
        ManifestCodec.writeExportListRequest(request, new ExportListRequest(List.of(orders)));

        assertEquals(new CommandLine(0, List.of(
                indexOf(orders),
                THIS_TOOL,
                "  machines: fx.Orders",
                "  symbols: none"), List.of()),
                CommandLine.run(CommandLine.Operation.LIST_EXPORTS, request));
    }

    @Test
    void marksAnIndexOfAnotherToolVersionAsRefused() throws IOException {
        Path docs = ProducerJars.archived(directory.resolve("docs.jar"), OutputFile.PUBLISHED_INDEX,
                index(new ToolVersion("0.0.1"), Fx.DOCS, List.of()));

        List<String> report = ExportIndexReport.lines(List.of(docs));

        assertEquals(refusedAs("written by tool version 0.0.1; this tool is " + ToolVersion.current()),
                report.get(report.size() - 1));
    }

    @Test
    void marksAMachineThatAnEarlierEntryDescribesAsRefused() throws IOException {
        Path first = ProducerJars.archived(directory.resolve("a/docs.jar"), OutputFile.PUBLISHED_INDEX,
                index(ToolVersion.current(), Fx.DOCS, List.of()));
        Path second = ProducerJars.archived(directory.resolve("b/docs.jar"), OutputFile.PUBLISHED_INDEX,
                index(ToolVersion.current(), Fx.DOCS, List.of()));

        List<String> report = ExportIndexReport.lines(List.of(first, second));

        assertEquals(refusedAs("the machine fx.Docs is also described by the export index of "
                + first.toAbsolutePath().normalize()), report.get(report.size() - 1));
    }

    @Test
    void marksAnIndexThatCannotBeReadAsRefused() throws IOException {
        Path broken = directory.resolve("broken");
        Files.createDirectories(Folder.METADATA.in(broken));
        Files.writeString(OutputFile.PUBLISHED_INDEX.in(broken), "{ not json", StandardCharsets.UTF_8);

        List<String> report = ExportIndexReport.lines(List.of(broken));

        assertEquals(indexOf(broken), report.get(0));
        assertEquals(true, report.get(1).startsWith(
                refusedAs("the StateGraph export index published by ")), report.get(1));
    }

    @Test
    void reportsNothingForAClasspathWithoutIndexes() throws IOException {
        Path empty = Files.createDirectories(Folder.CLASSES.in(directory));

        assertEquals(List.of("graphmaquina: no classpath entry carries a StateGraph export index"),
                ExportIndexReport.lines(List.of(empty, directory.resolve("absent"))));
    }
}
