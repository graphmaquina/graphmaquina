package io.github.graphmaquina.codegen.export;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.annotation.internal.SymbolKind;
import io.github.graphmaquina.codegen.CommandLine;
import io.github.graphmaquina.codegen.ExportListRequest;
import io.github.graphmaquina.codegen.ToolVersion;
import io.github.graphmaquina.codegen.manifest.ExportIndex;
import io.github.graphmaquina.codegen.manifest.ManifestCodec;
import io.github.graphmaquina.codegen.model.GenerationModel;
import io.github.graphmaquina.codegen.model.GraphDescriptor;
import io.github.graphmaquina.codegen.model.SourceLocation;
import io.github.graphmaquina.codegen.model.SymbolDescriptor;
import io.github.graphmaquina.codegen.name.CompilationId;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SourcePath;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.source.ProducerJars;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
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

    private static final String PUBLISHED = "META-INF/graphmaquina/exports.json";

    @TempDir
    Path directory;

    private static ExportIndex index(ToolVersion toolVersion, String facade, List<String> symbols) {
        String name = facade.substring(facade.lastIndexOf('.') + 1);
        GraphDescriptor graph = new GraphDescriptor(new TypeName(facade), new PackageName("fx"),
                new RenderedType("fx.Document"), new TypeName("fx." + name + "Status"), List.of(new StateName("DRAFT")),
                new TypeName("fx." + name + "Event"), List.of(new TransitionName("PUBLISH")), List.of(),
                new SourceLocation(new SourcePath("src/fx/" + name + ".java"), 1, 1));
        List<SymbolDescriptor> described = symbols.stream().map((String symbol) ->
                new SymbolDescriptor(new TypeName(symbol), new TypeName("fx." + name + "Guards"),
                new MemberName("ready"), Set.of(SymbolKind.GUARD), List.of(), Optional.empty(),
                new SourceLocation(new SourcePath("src/fx/" + name + "Guards.java"), 1, 1))).toList();
        return new ExportIndex(2, toolVersion, new CompilationId("io.github.graphmaquina:" + name.toLowerCase()
                + ":main"), new GenerationModel(List.of(graph), described),
                List.of(new TypeName(facade + "Graph.Transition")));
    }

    @Test
    void reportsEachIndexWithItsToolVersionMachinesAndSymbols() throws IOException {
        Path docs = ProducerJars.archived(directory.resolve("docs.jar"), PUBLISHED,
                index(ToolVersion.current(), "fx.Docs", List.of("fx.DocsGuardsRefs.Ready")));
        Path orders = ProducerJars.published(directory.resolve("orders"), "exports.json",
                index(ToolVersion.current(), "fx.Orders", List.of()));

        List<String> report = ExportIndexReport.report(List.of(docs, directory.resolve("absent"), orders));

        assertEquals(List.of(
                "graphmaquina export index: " + docs.toAbsolutePath().normalize(),
                "  tool version: " + ToolVersion.current(),
                "  machines: fx.Docs",
                "  symbols: fx.DocsGuardsRefs.Ready",
                "graphmaquina export index: " + orders.toAbsolutePath().normalize(),
                "  tool version: " + ToolVersion.current(),
                "  machines: fx.Orders",
                "  symbols: none"), report);
    }

    @Test
    void theCommandPrintsTheReportOfTheClasspathItsRequestNames() throws IOException {
        Path orders = ProducerJars.published(directory.resolve("orders"), "exports.json",
                index(ToolVersion.current(), "fx.Orders", List.of()));
        Path request = directory.resolve("list-exports-request.json");
        ManifestCodec.writeExportListRequest(request, new ExportListRequest(List.of(orders)));

        assertEquals(new CommandLine(0, List.of(
                "graphmaquina export index: " + orders.toAbsolutePath().normalize(),
                "  tool version: " + ToolVersion.current(),
                "  machines: fx.Orders",
                "  symbols: none"), List.of()),
                CommandLine.run("list-exports", "--request", request.toString()));
    }

    @Test
    void marksAnIndexOfAnotherToolVersionAsRefused() throws IOException {
        Path docs = ProducerJars.archived(directory.resolve("docs.jar"), PUBLISHED,
                index(new ToolVersion("0.0.1"), "fx.Docs", List.of()));

        List<String> report = ExportIndexReport.report(List.of(docs));

        assertEquals("  refused by " + DiagnosticCode.SG602.name() + ": written by tool version 0.0.1; this tool is "
                + ToolVersion.current(), report.get(report.size() - 1));
    }

    @Test
    void marksAMachineThatAnEarlierEntryDescribesAsRefused() throws IOException {
        Path first = ProducerJars.archived(directory.resolve("a/docs.jar"), PUBLISHED,
                index(ToolVersion.current(), "fx.Docs", List.of()));
        Path second = ProducerJars.archived(directory.resolve("b/docs.jar"), PUBLISHED,
                index(ToolVersion.current(), "fx.Docs", List.of()));

        List<String> report = ExportIndexReport.report(List.of(first, second));

        assertEquals("  refused by " + DiagnosticCode.SG602.name() + ": the machine fx.Docs is also described by the"
                + " export index of " + first.toAbsolutePath().normalize(), report.get(report.size() - 1));
    }

    @Test
    void marksAnIndexThatCannotBeReadAsRefused() throws IOException {
        Path broken = directory.resolve("broken");
        Files.createDirectories(broken.resolve("META-INF/graphmaquina"));
        Files.writeString(broken.resolve(PUBLISHED), "{ not json", StandardCharsets.UTF_8);

        List<String> report = ExportIndexReport.report(List.of(broken));

        assertEquals("graphmaquina export index: " + broken.toAbsolutePath().normalize(), report.get(0));
        assertEquals(true, report.get(1).startsWith("  refused by " + DiagnosticCode.SG602.name()
                + ": the StateGraph export index published by "), report.get(1));
    }

    @Test
    void reportsNothingForAClasspathWithoutIndexes() throws IOException {
        Path empty = Files.createDirectories(directory.resolve("classes"));

        assertEquals(List.of("graphmaquina: no classpath entry carries a StateGraph export index"),
                ExportIndexReport.report(List.of(empty, directory.resolve("absent"))));
    }
}
