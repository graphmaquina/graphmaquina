package io.github.graphmaquina.codegen.manifest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.graphmaquina.annotation.internal.SymbolKind;
import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.ExportListRequest;
import io.github.graphmaquina.codegen.ExportRequest;
import io.github.graphmaquina.codegen.GenerationRequest;
import io.github.graphmaquina.codegen.ToolVersion;
import io.github.graphmaquina.codegen.fixture.Folder;
import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.fixture.Jdk;
import io.github.graphmaquina.codegen.fixture.OutputFile;
import io.github.graphmaquina.codegen.fixture.RequestFile;
import io.github.graphmaquina.codegen.fixture.RequestMember;
import io.github.graphmaquina.codegen.fixture.Unnamed;
import io.github.graphmaquina.codegen.model.GenerationModel;
import io.github.graphmaquina.codegen.model.GraphDescriptor;
import io.github.graphmaquina.codegen.model.MemberDescriptor;
import io.github.graphmaquina.codegen.model.PropertyDescriptor;
import io.github.graphmaquina.codegen.model.SourceLocation;
import io.github.graphmaquina.codegen.model.SymbolDescriptor;
import io.github.graphmaquina.codegen.name.CompilationId;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.RelativePath;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Verifies the manifest codec: what schema 2 writes and reads back, and how a document of another schema is refused.
 */
class ManifestCodecTest {

    private static final ToolVersion TOOL = Fx.TOOL;
    private static final CompilationId DEMO = Fx.DEMO;
    /** A compilation on the classpath of {@link #DEMO}. */
    private static final CompilationId PEER = new CompilationId("fx:peer:main");
    private static final CompilationId EXAMPLE = new CompilationId("io.github.graphmaquina:example:main");
    private static final TypeName BILLING = new TypeName("fx.Billing");
    private static final TransitionName SHIP = new TransitionName("SHIP");
    /** Where a manifest says the processor leaves its inventory, in the tests that do not read it there. */
    private static final Path INVENTORY = OutputFile.PROCESSOR_INVENTORY.in(Path.of(""));
    private static final Path EXPORTS = Path.of("written-exports.json");
    /** Two entries of a class path that lists them against the order of their names. */
    private static final Path CORE_JAR = Path.of("/z/core.jar");
    private static final Path LIB_JAR = Path.of("/a/lib.jar");
    private static final RelativePath VALID_SOURCE = new RelativePath("fx/Valid.java");
    /** What the parameters of a test write for the NUL character, which a report of the tests cannot hold. */
    private static final String NUL = "a NUL character";

    @TempDir
    Path directory;

    private static SourceLocation origin() {
        return new SourceLocation(Fx.ORDERS_PATH, 10, 5);
    }

    @Test
    void aPublishedIndexRoundTripsWithoutExecutionPaths() throws IOException {
        ExportIndex index = new ExportIndex(2, TOOL, new CompilationId("fx:empty:main"),
            new GenerationModel(List.of(), List.of()), List.of());
        Path first = directory.resolve("first.json");
        Path second = directory.resolve("second.json");
        ManifestCodec.writeExports(first, index);
        ManifestCodec.writeExports(second, ManifestCodec.readExports(first));
        assertEquals(Files.readString(first), Files.readString(second));
        assertFalse(Files.readString(first).contains(directory.toString()));
    }

    /**
     * Every writer breaks lines with LF alone: the request, an index, a manifest, an inventory and the processor
     * inventory. Only the processor inventory ends with a line break.
     */
    @Test
    void everyWriterBreaksLinesWithLfAndOnlyTheProcessorInventoryEndsWithOne() throws IOException {
        Path request = requestFile();
        writeDemoRequest(request);
        Path exports = directory.resolve(EXPORTS);
        ManifestCodec.writeExports(exports, index(DEMO));
        Path compile = compileFile();
        ManifestCodec.writeCompile(compile, new CompileManifest(2, TOOL, index(DEMO),
            List.of(index(PEER)), INVENTORY,
            List.of(Fx.DOCS_GRAPH_SOURCE)));
        Path owned = OutputFile.OWNED_OUTPUTS.in(directory);
        ManifestCodec.writeOwned(owned, new OwnedOutputs(2, List.of(Fx.DOCS_COMPANION.sourceFile()),
            List.of(Fx.DOCS_COMPANION.topLevelBinaryName().classFile()),
            List.of(OutputFile.PUBLISHED_INDEX.path()), List.of()));
        Path processor = OutputFile.PROCESSOR_INVENTORY.in(directory);
        ManifestCodec.writeProcessorInventory(processor, List.of(Fx.DOCS_COMPANION));

        for (Path file : List.of(request, exports, compile, owned, processor)) {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            assertTrue(text.contains("\n"), file.toString());
            assertFalse(text.contains("\r"), file.toString());
            assertEquals(file.equals(processor), text.endsWith("\n"), file.toString());
        }
    }

    @Test
    void rejectsUnknownSchemaVersion() throws IOException {
        Path file = directory.resolve("future.json");
        Files.writeString(file, """
            {
              "schemaVersion": 99,
              "toolVersion": "2.0.0-test",
              "compilationId": "fx:empty:main",
              "model": { "graphs": [], "symbols": [] },
              "annotationTypes": []
            }
            """);
        assertThrows(CodegenException.class, () -> ManifestCodec.readExports(file));
    }

    /**
     * A number member is read exactly: a fraction or a value beyond the member's range is refused, never
     * truncated into a schema this tool reads with the wrong rules or called a schema it is not.
     */
    @ParameterizedTest
    @ValueSource(strings = {"2.9", "4294967298", "1.5"})
    void rejectsASchemaVersionThatIsNotAnExactInteger(String schemaVersion) throws IOException {
        Path file = directory.resolve("inexact.json");
        Files.writeString(file, """
            {
              "schemaVersion": %s,
              "toolVersion": "2.0.0-test",
              "compilationId": "fx:empty:main",
              "model": { "graphs": [], "symbols": [] },
              "annotationTypes": []
            }
            """.formatted(schemaVersion));

        CodegenException failure = assertThrows(CodegenException.class, () -> ManifestCodec.readExports(file));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertEquals("member 'schemaVersion' must be a 32-bit integer in " + file + ", but is " + schemaVersion,
            failure.getMessage());
    }

    @Test
    void rejectsAnOriginPositionThatIsNotAnExactInteger() throws IOException {
        GraphDescriptor graph = orders(List.of(Fx.SUBMIT), List.of());
        Path file = directory.resolve("origin.json");
        ManifestCodec.writeExports(file, new ExportIndex(2, TOOL, DEMO, new GenerationModel(List.of(graph), List.of()),
            List.of()));
        Files.writeString(file, Files.readString(file).replace("\"line\": 10", "\"line\": 10.5"));

        CodegenException failure = assertThrows(CodegenException.class, () -> ManifestCodec.readExports(file));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertEquals("member 'line' must be a 64-bit integer in " + file + ", but is 10.5", failure.getMessage());
    }

    /**
     * A number whose exponent lies beyond the range a {@link java.math.BigDecimal} holds is well-formed JSON all the
     * same. Wherever it stands, it is refused like any other invalid value: with {@code SG602}, naming the file and
     * the place of the number in the document.
     */
    @ParameterizedTest
    @CsvSource({
        "schemaVersion, 1e99999999999, $.schemaVersion",
        "line, 1E2147483649, $.model.graphs[0].origin.line"})
    void rejectsANumberWhoseExponentIsOutOfRange(String member, String number, String place) throws IOException {
        GraphDescriptor graph = orders(List.of(Fx.SUBMIT), List.of());
        Path file = directory.resolve("exponent.json");
        ManifestCodec.writeExports(file, new ExportIndex(2, TOOL, DEMO, new GenerationModel(List.of(graph), List.of()),
            List.of()));
        Files.writeString(file, Files.readString(file)
            .replaceFirst("\"" + member + "\": \\d+", "\"" + member + "\": " + number));

        CodegenException failure = assertThrows(CodegenException.class, () -> ManifestCodec.readExports(file));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertEquals("number with an exponent out of range in " + file + ": " + number + " at path " + place,
            failure.getMessage());
    }

    /**
     * Such a number that is an element of an array is placed at the index of that element, the one just read, not
     * at the index of the element that would follow it.
     */
    @Test
    void placesANumberWhoseExponentIsOutOfRangeAtItsOwnArrayIndex() throws IOException {
        Path file = OutputFile.PROCESSOR_INVENTORY.in(directory);
        Files.writeString(file, "{\"schemaVersion\": 2, \"generatedTypes\": [1e99999999999]}\n");

        CodegenException failure =
            assertThrows(CodegenException.class, () -> ManifestCodec.readProcessorInventory(file));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertEquals("number with an exponent out of range in " + file + ": 1e99999999999 at path $.generatedTypes[0]",
            failure.getMessage());
    }

    /**
     * Strict JSON can escape a surrogate that is not half of a pair, which no UTF-8 file can hold, so the tools could
     * not write the value back. Every file the codec reads refuses one, in a string or in a name, with {@code SG602},
     * naming the file, the surrogate and its place; a pair, escaped or not, is read as the character it encodes.
     */
    @Test
    void rejectsAnUnpairedSurrogateInAStringOrAName() throws IOException {
        Path request = requestFile();
        writeDemoRequest(request);
        Files.writeString(request, Files.readString(request).replace(DEMO.value(), "fx:demo\\ud800:main"));
        Path inventory = OutputFile.PROCESSOR_INVENTORY.in(directory);
        Files.writeString(inventory, "{\"schemaVersion\": 2, \"generatedTypes\": [], \"x\\udc00\": 1}\n");
        Path paired = directory.resolve("paired-inventory.json");
        Files.writeString(paired, "{\"schemaVersion\": 2, \"generatedTypes\": [\"fx.A\\ud83d\\ude00\"]}\n");

        CodegenException value = assertThrows(CodegenException.class, () -> ManifestCodec.readRequest(request));
        CodegenException name =
            assertThrows(CodegenException.class, () -> ManifestCodec.readProcessorInventory(inventory));

        assertEquals(DiagnosticCode.SG602, value.code());
        assertEquals(malformed(request, "an unpaired surrogate \\ud800 at path $.compilationId"),
            value.getMessage());
        assertEquals(DiagnosticCode.SG602, name.code());
        assertEquals(malformed(inventory, "an unpaired surrogate \\udc00 at path $.x\\udc00"),
            name.getMessage());
        assertEquals(List.of(new TypeName("fx.A\ud83d\ude00")), ManifestCodec.readProcessorInventory(paired));
    }

    /** The branch that names content after the document is the one a reader sees, not the parser's advice. */
    @Test
    void reportsContentAfterTheDocumentAsTrailingContent() throws IOException {
        Path file = requestFile();
        writeDemoRequest(file);
        Files.writeString(file, Files.readString(file) + " {\"extra\": true}");

        CodegenException failure = assertThrows(CodegenException.class, () -> ManifestCodec.readRequest(file));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertEquals("unexpected trailing content in " + file, failure.getMessage());
    }

    /** What an interrupted write leaves behind is reported against the file, so a user knows what to delete. */
    @Test
    void namesTheFileOfADocumentThatEndsEarly() throws IOException {
        Path file = OutputFile.PENDING_OWNED_OUTPUTS.in(directory);
        Files.writeString(file, "{\n  \"schemaVersion\": 2,\n  \"sources\": [\n    \"fx/DocsGraph.java\",\n");

        CodegenException failure = assertThrows(CodegenException.class, () -> ManifestCodec.readOwned(file));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertEquals(malformed(file, "End of input at line 5 column 1 path $.sources[1]"),
            failure.getMessage());
    }

    /** A write cut off inside a multi-byte character leaves bytes that are not UTF-8, reported against the file. */
    @Test
    void namesTheFileOfADocumentCutOffInsideAMultiByteCharacter() throws IOException {
        Path file = OutputFile.PENDING_OWNED_OUTPUTS.in(directory);
        byte[] document = "{\n  \"schemaVersion\": 2,\n  \"sources\": [\n    \"fx/Café"
            .getBytes(StandardCharsets.UTF_8);
        Files.write(file, Arrays.copyOf(document, document.length - 1));

        CodegenException failure = assertThrows(CodegenException.class, () -> ManifestCodec.readOwned(file));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertEquals(malformed(file, "bytes that are not UTF-8 text"), failure.getMessage());
    }

    /**
     * A strict reader describes a comment as something a lenient mode would accept; nobody reading these files
     * can choose that mode, so the description keeps the position and drops the advice and its link.
     */
    @Test
    void namesTheFileOfADocumentThatIsNotStrictJsonWithoutAdviceItsReaderCannotFollow() throws IOException {
        Path file = directory.resolve("commented.json");
        Files.writeString(file, "{\"schemaVersion\": 2, // the current schema\n \"generatedTypes\": []}\n");

        CodegenException failure =
            assertThrows(CodegenException.class, () -> ManifestCodec.readProcessorInventory(file));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertEquals(
            malformed(file, "content that strict JSON does not allow at line 1 column 23 path $.schemaVersion"),
            failure.getMessage());
    }

    /** A control character belongs in no string of strict JSON unescaped, though a legacy reader takes it. */
    @Test
    void rejectsAStringThatHoldsAnUnescapedControlCharacter() throws IOException {
        Path file = OutputFile.PROCESSOR_INVENTORY.in(directory);
        Files.writeString(file, "{\"schemaVersion\": 2, \"generatedTypes\": [\"fx.\tDocs_\"]}\n");

        CodegenException failure =
            assertThrows(CodegenException.class, () -> ManifestCodec.readProcessorInventory(file));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertTrue(failure.getMessage().startsWith(malformed(file, "Unescaped control characters")),
            failure.getMessage());
    }

    @Test
    void anExportListRequestRoundTripsKeepingTheOrderOfItsClasspath() throws IOException {
        Path file = RequestFile.LIST_EXPORTS.in(directory);
        ExportListRequest request = new ExportListRequest(List.of(CORE_JAR, LIB_JAR));

        ManifestCodec.writeExportListRequest(file, request);

        assertEquals(request, ManifestCodec.readExportListRequest(file));
        assertEquals("""
            {
              "classpath": [
                "/z/core.jar",
                "/a/lib.jar"
              ]
            }""", Files.readString(file));
    }

    @Test
    void anExportRequestRoundTripsKeepingTheOrderOfItsClasspath() throws IOException {
        Path file = RequestFile.EXPORT.in(directory);
        Path classes = Path.of("/b/classes");
        ExportRequest request =
                new ExportRequest(classes, List.of(classes, CORE_JAR, LIB_JAR), Path.of("/b/dot"));

        ManifestCodec.writeExportRequest(file, request);

        assertEquals(request, ManifestCodec.readExportRequest(file));
        assertEquals("""
            {
              "classesOutput": "/b/classes",
              "classpath": [
                "/b/classes",
                "/z/core.jar",
                "/a/lib.jar"
              ],
              "outputDirectory": "/b/dot"
            }""", Files.readString(file));
    }

    @Test
    void rejectsAnExportRequestWithoutItsOutputDirectory() throws IOException {
        Path file = RequestFile.EXPORT.in(directory);
        Files.writeString(file, "{\"classesOutput\": \"/b/classes\", \"classpath\": []}");

        CodegenException refused = assertThrows(CodegenException.class, () -> ManifestCodec.readExportRequest(file));

        assertEquals(DiagnosticCode.SG602, refused.code());
        assertTrue(refused.getMessage().contains("outputDirectory"), refused.getMessage());
    }

    @Test
    void rejectsMissingMandatoryMember() throws IOException {
        Path file = directory.resolve("incomplete.json");
        Files.writeString(file, """
            {
              "schemaVersion": 2,
              "compilationId": "fx:empty:main",
              "model": { "graphs": [], "symbols": [] },
              "annotationTypes": []
            }
            """);
        assertThrows(CodegenException.class, () -> ManifestCodec.readExports(file));
    }

    @Test
    void rejectsDuplicateKeys() throws IOException {
        Path file = directory.resolve("duplicate.json");
        Files.writeString(file, """
            {
              "schemaVersion": 2,
              "schemaVersion": 2,
              "toolVersion": "2.0.0-test",
              "compilationId": "fx:empty:main",
              "model": { "graphs": [], "symbols": [] },
              "annotationTypes": []
            }
            """);
        assertThrows(CodegenException.class, () -> ManifestCodec.readExports(file));
    }

    @Test
    void symbolDescriptorPropertyIsOmittedWhenAbsentAndRoundTripsWhenPresent() throws IOException {
        TypeName host = new TypeName("PaymentActions");
        SymbolDescriptor withoutProperty = new SymbolDescriptor(new TypeName("fx.PaymentActions.Authorize"),
            host, Fx.AUTHORIZE, Set.of(SymbolKind.ACTION),
            List.of(new MemberDescriptor(Fx.PAYMENT_ACTIONS, Fx.AUTHORIZE, List.of(),
            Jdk.VOID, SymbolKind.ACTION, false, origin())), Optional.empty(), origin());
        ExportIndex indexWithout = new ExportIndex(2, TOOL, DEMO,
            new GenerationModel(List.of(), List.of(withoutProperty)), List.of());
        Path fileWithout = directory.resolve("without-property.json");
        ManifestCodec.writeExports(fileWithout, indexWithout);
        assertFalse(Files.readString(fileWithout).contains("\"property\""));
        assertEquals(indexWithout, ManifestCodec.readExports(fileWithout));

        MemberName amount = new MemberName("amount");
        SymbolDescriptor withProperty = new SymbolDescriptor(new TypeName("fx.PaymentActions.Amount"),
            host, amount, Set.of(SymbolKind.PROPERTY), List.of(),
            Optional.of(new PropertyDescriptor(Fx.PAYMENT_ACTIONS, amount,
            new MemberName("getAmount"), true, origin())), origin());
        ExportIndex indexWith = new ExportIndex(2, TOOL, DEMO, new GenerationModel(List.of(), List.of(withProperty)),
            List.of());
        Path fileWith = directory.resolve("with-property.json");
        ManifestCodec.writeExports(fileWith, indexWith);
        assertTrue(Files.readString(fileWith).contains("\"property\""));
        assertEquals(indexWith, ManifestCodec.readExports(fileWith));
    }

    @Test
    void writingSortsIdentityListsRegardlessOfInputOrder() throws IOException {
        GraphDescriptor orders = orders(List.of(Fx.SUBMIT, SHIP), List.of());
        GraphDescriptor billing = billing();
        TypeName a = new TypeName("a");
        TypeName b = new TypeName("b");

        ExportIndex ordersFirst = new ExportIndex(2, TOOL, DEMO,
            new GenerationModel(List.of(orders, billing), List.of()),
            List.of(b, a));
        ExportIndex billingFirst = new ExportIndex(2, TOOL, DEMO,
            new GenerationModel(List.of(billing, orders), List.of()),
            List.of(a, b));

        Path first = directory.resolve("orders-first.json");
        Path second = directory.resolve("billing-first.json");
        ManifestCodec.writeExports(first, ordersFirst);
        ManifestCodec.writeExports(second, billingFirst);
        assertEquals(Files.readString(first), Files.readString(second));
    }

    /**
     * An index is written with its graphs, its symbols, each graph's peers, each symbol's kinds and candidates, the
     * candidates by name and then by their parameter types, and its annotation types sorted, while a graph's states
     * and transitions and a candidate's parameter types keep the order they were given in.
     */
    @Test
    void writesTheIdentityListsOfAnIndexSortedAndItsOtherListsInTheirOrder() throws IOException {
        MemberName archive = new MemberName("archive");
        MemberDescriptor wide = new MemberDescriptor(Fx.HANDLERS, archive,
            List.of(new RenderedType("int"), Fx.RENDERED_ORDER), Jdk.VOID, SymbolKind.ACTION,
            false, origin());
        MemberDescriptor narrow = new MemberDescriptor(Fx.HANDLERS, archive,
            List.of(Fx.RENDERED_ORDER), Jdk.VOID, SymbolKind.ACTION, false, origin());
        MemberDescriptor approve = new MemberDescriptor(Fx.HANDLERS, new MemberName("approve"),
            List.of(Fx.RENDERED_ORDER), new RenderedType("boolean"), SymbolKind.GUARD, false, origin());
        SymbolDescriptor zeta = new SymbolDescriptor(new TypeName("fx.HandlersRefs.Zeta"), Unnamed.HANDLERS,
            new MemberName("zeta"), Set.of(SymbolKind.GUARD, SymbolKind.CONDITION), List.of(wide, approve, narrow),
            Optional.empty(), origin());
        SymbolDescriptor alpha = new SymbolDescriptor(new TypeName("fx.HandlersRefs.Alpha"), Unnamed.HANDLERS,
            new MemberName("alpha"), Set.of(SymbolKind.ACTION), List.of(narrow), Optional.empty(), origin());
        GraphDescriptor orders = orders(List.of(Fx.SUBMIT, SHIP), List.of(Fx.PAGES, BILLING));
        GraphDescriptor billing = billing();
        Path file = directory.resolve(EXPORTS);

        ManifestCodec.writeExports(file, new ExportIndex(2, TOOL, DEMO,
            new GenerationModel(List.of(orders, billing), List.of(zeta, alpha)),
            List.of(Fx.ORDERS_TRANSITION, new TypeName("fx.BillingGraph.Definition"))));

        JsonObject index = parse(file);
        JsonObject model = index.getAsJsonObject("model");
        JsonArray graphs = model.getAsJsonArray(GRAPHS);
        assertEquals(List.of("fx.Billing", "fx.Orders"), memberValues(graphs, "facade"));
        JsonObject ordersJson = graphs.get(1).getAsJsonObject();
        assertEquals(List.of("fx.Billing", "fx.Pages"), strings(ordersJson.getAsJsonArray("peers")));
        assertEquals(List.of(Fx.NEW, Fx.DONE),
            strings(ordersJson.getAsJsonArray("states")).stream().map(StateName::new).toList());
        assertEquals(List.of(Fx.SUBMIT, SHIP),
            strings(ordersJson.getAsJsonArray("transitions")).stream().map(TransitionName::new).toList());
        JsonArray symbols = model.getAsJsonArray("symbols");
        assertEquals(List.of("fx.HandlersRefs.Alpha", "fx.HandlersRefs.Zeta"), memberValues(symbols, "qualifiedName"));
        JsonObject zetaJson = symbols.get(1).getAsJsonObject();
        assertEquals(List.of("CONDITION", "GUARD"), strings(zetaJson.getAsJsonArray("kinds")));
        JsonArray candidates = zetaJson.getAsJsonArray("candidates");
        assertEquals(List.of("approve", "archive", "archive"), memberValues(candidates, "name"));
        assertEquals(List.of("fx.Order"),
            strings(candidates.get(1).getAsJsonObject().getAsJsonArray("parameterTypes")));
        assertEquals(List.of("int", "fx.Order"),
            strings(candidates.get(2).getAsJsonObject().getAsJsonArray("parameterTypes")));
        assertEquals(List.of("fx.BillingGraph.Definition", "fx.OrdersGraph.Transition"),
            strings(index.getAsJsonArray("annotationTypes")));
    }

    /** A manifest is written with its dependencies sorted by their identifier and its owned sources sorted. */
    @Test
    void writesTheDependenciesAndTheOwnedSourcesOfAManifestSorted() throws IOException {
        Path file = compileFile();

        ManifestCodec.writeCompile(file, new CompileManifest(2, TOOL, index(DEMO),
            List.of(index(new CompilationId("fx:zeta:main")), index(new CompilationId("fx:alpha:main"))), INVENTORY,
            List.of(new RelativePath("fx/ZetaGraph.java"), new RelativePath("fx/AlphaGraph.java"))));

        JsonObject manifest = parse(file);
        assertEquals(List.of("fx:alpha:main", "fx:zeta:main"),
            memberValues(manifest.getAsJsonArray("dependencies"), "compilationId"));
        assertEquals(List.of("fx/AlphaGraph.java", "fx/ZetaGraph.java"),
            strings(manifest.getAsJsonArray("ownedSources")));
    }

    /** An inventory is written with each of its four lists sorted, and the processor inventory with its types. */
    @Test
    void writesTheListsOfBothInventoriesSorted() throws IOException {
        Path owned = OutputFile.OWNED_OUTPUTS.in(directory);
        Path processor = OutputFile.PROCESSOR_INVENTORY.in(directory);

        ManifestCodec.writeOwned(owned, new OwnedOutputs(2, List.of(new RelativePath("fx/Zeta_.java"),
            new RelativePath("fx/Alpha_.java")), List.of(new RelativePath("fx/Zeta_.class"),
            new RelativePath("fx/Alpha_.class")), List.of(new RelativePath("META-INF/z.json"),
            new RelativePath("META-INF/a.json")), List.of(new RelativePath("fx/Zeta.class"),
            new RelativePath("fx/Alpha.class"))));
        ManifestCodec.writeProcessorInventory(processor, List.of(new TypeName("fx.Zeta_"), new TypeName("fx.Alpha_")));

        JsonObject inventory = parse(owned);
        assertEquals(List.of("fx/Alpha_.java", "fx/Zeta_.java"), strings(inventory.getAsJsonArray("sources")));
        assertEquals(List.of("fx/Alpha_.class", "fx/Zeta_.class"), strings(inventory.getAsJsonArray("binaries")));
        assertEquals(List.of("META-INF/a.json", "META-INF/z.json"), strings(inventory.getAsJsonArray("resources")));
        assertEquals(List.of("fx/Alpha.class", "fx/Zeta.class"),
            strings(inventory.getAsJsonArray("excludedBinaries")));
        assertEquals(List.of("fx.Alpha_", "fx.Zeta_"), strings(parse(processor).getAsJsonArray("generatedTypes")));
    }

    @Test
    void compileManifestRoundTripsWithDependenciesAndOwnedSources() throws IOException {
        ExportIndex local = new ExportIndex(2, TOOL, DEMO, new GenerationModel(List.of(), List.of()),
            List.of(new TypeName("io.github.graphmaquina.symbol.Authorize")));
        ExportIndex dependency = new ExportIndex(2, TOOL, PEER,
            new GenerationModel(List.of(), List.of()), List.of());
        CompileManifest manifest = new CompileManifest(2, TOOL, local, List.of(dependency),
            OutputFile.PENDING_INDEX.in(Path.of("")), List.of(new RelativePath("fx/Authorize.java")));

        Path file = compileFile();
        ManifestCodec.writeCompile(file, manifest);
        assertEquals(manifest, ManifestCodec.readCompile(file));
    }

    /** The index of the compilation itself comes first, so what is reported of an index starts with its own. */
    @Test
    void aCompileManifestListsItsOwnIndexAndItsAnnotationTypesBeforeTheOnesOfItsClasspath() {
        TypeName own = new TypeName("fx.Own");
        TypeName shared = new TypeName("fx.Shared");
        TypeName peer = new TypeName("ax.Peer");
        ExportIndex local = new ExportIndex(2, TOOL, DEMO, new GenerationModel(List.of(), List.of()),
            List.of(own, shared));
        ExportIndex dependency = new ExportIndex(2, TOOL, PEER,
            new GenerationModel(List.of(), List.of()), List.of(shared, peer));
        CompileManifest manifest = new CompileManifest(2, TOOL, local, List.of(dependency),
            INVENTORY, List.of());

        assertEquals(List.of(local, dependency), manifest.indexes());
        assertEquals(List.of(own, shared, peer), List.copyOf(manifest.annotationTypes()));
    }

    @Test
    void rejectsOwnedSourcePathEscapingRootOnWrite() {
        ExportIndex local = new ExportIndex(2, TOOL, DEMO, new GenerationModel(List.of(), List.of()), List.of());
        CompileManifest manifest = new CompileManifest(2, TOOL, local, List.of(),
            OutputFile.PENDING_INDEX.in(Path.of("")), List.of(new RelativePath("../Escaped.java")));
        Path file = directory.resolve("escaping.json");
        assertThrows(CodegenException.class, () -> ManifestCodec.writeCompile(file, manifest));
    }

    /**
     * An owned source must name a file below the generated source root. One that has a root, as {@code /x.java} has
     * here and {@code \x.java} or {@code C:x.java} would have on Windows, one with a {@code ..} segment, one that names
     * the root itself, as {@code .} and the empty path do, and one no path can spell, such as one holding the NUL
     * character, are refused with {@code SG602}, both when a manifest is written and when it is read.
     */
    @ParameterizedTest
    @ValueSource(strings = {"/x.java", "../x.java", ".", "", NUL})
    void refusesAnOwnedSourceThatNamesNoFileBelowItsRoot(String entry) throws IOException {
        String ownedSource = entry.equals(NUL) ? "fx/X\u0000.java" : entry;
        Path written = compileFile();

        CodegenException onWrite = assertThrows(CodegenException.class,
            () -> ManifestCodec.writeCompile(written, manifest(INVENTORY, List.of(new RelativePath(ownedSource)))));

        assertEquals(DiagnosticCode.SG602, onWrite.code());
        assertFalse(Files.exists(written));
        Path read = altered(INVENTORY, VALID_SOURCE, entry.equals(NUL) ? "fx/X\\u0000.java" : entry);
        CodegenException onRead = assertThrows(CodegenException.class, () -> ManifestCodec.readCompile(read));
        assertEquals(DiagnosticCode.SG602, onRead.code());
    }

    /** The reader refuses such a manifest, so the writer does before it replaces the one the build holds. */
    @Test
    void refusesToWriteAnOwnedSourceThatIsNoJavaSource() {
        Path file = directory.resolve("manifest.json");
        CompileManifest manifest = manifest(INVENTORY, List.of(Fx.DOCS_GRAPH_SOURCE,
            new RelativePath("fx/notes.txt")));

        CodegenException failure =
            assertThrows(CodegenException.class, () -> ManifestCodec.writeCompile(file, manifest));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertEquals("inventory path 'fx/notes.txt' names no Java source in " + file, failure.getMessage());
        assertFalse(Files.exists(file));
    }

    /**
     * The processor inventory is a file the processor writes and the build reads back, so one that no path can spell,
     * such as one holding the NUL character, is refused with {@code SG602} naming the manifest when that is read.
     */
    @Test
    void refusesAProcessorInventoryThatNoPathCanSpell() throws IOException {
        String inventory = "work/inventory\u0000.json";
        RelativePath valid = new RelativePath("work/inventory.json");
        Path read = altered(valid.toPath(), valid, "work/inventory\\u0000.json");
        CodegenException onRead = assertThrows(CodegenException.class, () -> ManifestCodec.readCompile(read));
        assertEquals(DiagnosticCode.SG602, onRead.code());
        assertEquals("processor inventory '" + inventory + "' is not a path in " + read, onRead.getMessage());
    }

    /** A request round-trips as one flat object, with its sources and its classpath in the order it gives them. */
    @Test
    void generationRequestRoundTripsAsFlatJson() throws IOException {
        GenerationRequest request = buildRequest(
            List.of(mainSources(), Folder.PROJECT.in(directory).resolve("src/extra/java")),
            List.of(directory.resolve("deps/two.jar"), directory.resolve("deps/one.jar")), generatedSources(),
            EXAMPLE);

        Path file = requestFile();
        ManifestCodec.writeRequest(file, request);
        String json = Files.readString(file);
        assertEquals(1, json.chars().filter(character -> character == '{').count());
        assertEquals(request, ManifestCodec.readRequest(file));
    }

    /**
     * The release and the encoding of the compilation are optional members, each read on its own: a request names
     * them when the build knows them, and a member it leaves out, whether or not it names the other, is read as
     * release 21 or as UTF-8, the values of a request that names neither.
     * Both are written back as they were read.
     */
    @Test
    void generationRequestReadsTheReleaseAndTheEncodingItNamesAndDefaultsTheOthers() throws IOException {
        Path older = Files.writeString(directory.resolve("older.json"), requestJson(""), StandardCharsets.UTF_8);
        Path newer = Files.writeString(directory.resolve("newer.json"),
                requestJson(",\n  \"release\": 25,\n  \"encoding\": \"ISO-8859-1\""), StandardCharsets.UTF_8);
        Path releaseOnly = Files.writeString(directory.resolve("release-only.json"),
                requestJson(",\n  \"release\": 25"), StandardCharsets.UTF_8);
        Path encodingOnly = Files.writeString(directory.resolve("encoding-only.json"),
                requestJson(",\n  \"encoding\": \"ISO-8859-1\""), StandardCharsets.UTF_8);

        GenerationRequest defaults = ManifestCodec.readRequest(older);
        GenerationRequest named = ManifestCodec.readRequest(newer);
        GenerationRequest release = ManifestCodec.readRequest(releaseOnly);
        GenerationRequest encoding = ManifestCodec.readRequest(encodingOnly);

        assertEquals(21, defaults.release());
        assertEquals(StandardCharsets.UTF_8, defaults.encoding());
        assertEquals(25, named.release());
        assertEquals(StandardCharsets.ISO_8859_1, named.encoding());
        assertEquals(25, release.release());
        assertEquals(StandardCharsets.UTF_8, release.encoding());
        assertEquals(21, encoding.release());
        assertEquals(StandardCharsets.ISO_8859_1, encoding.encoding());
        Path written = directory.resolve("written.json");
        ManifestCodec.writeRequest(written, named);
        assertEquals(named, ManifestCodec.readRequest(written));
    }

    /** A build whose encoder writes {@code null} for what it does not know names neither member. */
    @Test
    void generationRequestReadsANullReleaseAndANullEncodingAsAbsentOnes() throws IOException {
        Path file = Files.writeString(requestFile(),
                requestJson(",\n  \"release\": null,\n  \"encoding\": null"), StandardCharsets.UTF_8);

        GenerationRequest request = ManifestCodec.readRequest(file);

        assertEquals(21, request.release());
        assertEquals(StandardCharsets.UTF_8, request.encoding());
    }

    /** A release or an encoding the generator cannot use is refused as a malformed request, naming the member. */
    @Test
    void generationRequestRejectsAReleaseOrAnEncodingItCannotUse() throws IOException {
        Map<String, RequestMember> members = new LinkedHashMap<>();
        members.put("\"release\": \"25\"", RequestMember.RELEASE);
        members.put("\"release\": 21.5", RequestMember.RELEASE);
        members.put("\"encoding\": 8", RequestMember.ENCODING);
        members.put("\"encoding\": \"no-such-encoding\"", RequestMember.ENCODING);
        for (Map.Entry<String, RequestMember> member : members.entrySet()) {
            Path file = Files.writeString(requestFile(),
                    requestJson(",\n  " + member.getKey()), StandardCharsets.UTF_8);

            CodegenException failure = assertThrows(CodegenException.class, () -> ManifestCodec.readRequest(file));

            assertEquals(DiagnosticCode.SG602, failure.code(), member.getKey());
            assertTrue(failure.getMessage().contains("'" + member.getValue() + "'"), failure.getMessage());
            assertTrue(failure.getMessage().contains(file.toString()), failure.getMessage());
        }
    }

    /** A request with the eight members every request carries, followed by {@code extra}, as JSON text. */
    private String requestJson(String extra) {
        return """
            {
              "projectDirectory": "%1$s",
              "sources": ["%1$s/src"],
              "classpath": [],
              "sourcesOutput": "%1$s/generated",
              "processorSourcesOutput": "%1$s/processor",
              "classesOutput": "%1$s/classes",
              "workDirectory": "%1$s/work",
              "compilationId": "fx:demo:main"%2$s
            }
            """.formatted(directory.toString().replace("\\", "\\\\"), extra);
    }

    @Test
    void generationRequestRejectsBlankCompilationId() {
        assertThrows(IllegalArgumentException.class, () -> buildRequest(
            List.of(mainSources()), List.of(), generatedSources(),
            new CompilationId("  ")));
    }

    @Test
    void generationRequestRejectsOverlappingSourceAndOutputDirectories() {
        Path sourceDirectory = mainSources();
        assertThrows(IllegalArgumentException.class, () ->
            buildRequest(List.of(sourceDirectory), List.of(), sourceDirectory, EXAMPLE));
    }

    /**
     * A relative path names the directory it resolves to from the working directory, so the overlap between a
     * source directory and an output directory is the same whether either of them is spelled relatively.
     */
    @Test
    void generationRequestRejectsAnOverlapSpelledOnceRelativelyAndOnceAbsolutely() {
        Path relative = Path.of("build", "overlap", "src", "main", "java");
        Path absolute = relative.toAbsolutePath();

        assertThrows(IllegalArgumentException.class, () ->
            buildRequest(List.of(relative), List.of(), absolute, EXAMPLE));
        assertThrows(IllegalArgumentException.class, () ->
            buildRequest(List.of(absolute), List.of(), Folder.GENERATED.in(relative), EXAMPLE));
    }

    @Test
    void aGraphCarriesItsTransitionEnumAndIdentifiersRightAfterItsStates() throws IOException {
        GraphDescriptor graph = orders(List.of(Fx.SUBMIT, SHIP), List.of());
        ExportIndex index = new ExportIndex(2, TOOL, DEMO, new GenerationModel(List.of(graph), List.of()), List.of());
        Path file = directory.resolve("graph.json");
        ManifestCodec.writeExports(file, index);

        String json = Files.readString(file);
        assertEquals(List.of("facade", "packageName", "entityType", "stateType", "states", "transitionType",
                "transitions", "peers", "origin"), members(json));
        assertEquals(index, ManifestCodec.readExports(file));
    }

    @Test
    void rejectsAGraphWithoutItsTransitionEnumOrItsIdentifiers() throws IOException {
        for (String missing : List.of("transitionType", "transitions")) {
            Path file = directory.resolve("without-" + missing + ".json");
            Files.writeString(file, """
                {
                  "schemaVersion": 2,
                  "toolVersion": "2.0.0-test",
                  "compilationId": "fx:demo:main",
                  "model": {
                    "graphs": [
                      {
                        "facade": "fx.Orders", "packageName": "fx", "entityType": "fx.Order",
                        "stateType": "fx.Status", "states": ["NEW", "DONE"],
                        "transitionType": "fx.OrderTransition", "transitions": ["SUBMIT"], "peers": [],
                        "origin": {"path": "fx/Orders.java", "line": 10, "column": 5}
                      }
                    ],
                    "symbols": []
                  },
                  "annotationTypes": []
                }
                """.replace("\"" + missing + "\"", "\"absent\""));

            CodegenException failure =
                assertThrows(CodegenException.class, () -> ManifestCodec.readExports(file));
            assertEquals(DiagnosticCode.SG602, failure.code());
            assertTrue(failure.getMessage().contains("missing member '" + missing + "'"),
                failure.getMessage());
        }
    }

    @Test
    void rejectsACompileManifestOfAnotherSchemaBeforeReadingAnyGraphOfIt() throws IOException {
        Path file = directory.resolve("other-schema-compile.json");
        Files.writeString(file, """
            {
              "schemaVersion": 99,
              "toolVersion": "2.0.0-test",
              "local": {"graphs": "not a model"},
              "dependencies": [],
              "processorInventory": "META-INF/graphmaquina/pending-exports.json",
              "ownedSources": ["fx/OrdersGraph.java"]
            }
            """);

        CodegenException failure = assertThrows(CodegenException.class, () -> ManifestCodec.readCompile(file));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertEquals(unsupportedSchema(file), failure.getMessage());
    }

    @Test
    void rejectsAProcessorInventoryOfAnotherSchema() throws IOException {
        Path file = OutputFile.PROCESSOR_INVENTORY.in(directory);
        Files.writeString(file, "{\"schemaVersion\": 99, \"generatedTypes\": [\"fx.Docs_\"]}\n");

        CodegenException failure =
            assertThrows(CodegenException.class, () -> ManifestCodec.readProcessorInventory(file));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertEquals(unsupportedSchema(file), failure.getMessage());
    }

    /** The tool never consumes an inventory of a schema it does not read. */
    @Test
    void rejectsAnOwnershipInventoryOfAnotherSchema() throws IOException {
        Path file = OutputFile.OWNED_OUTPUTS.in(directory);
        Files.writeString(file, """
            {
              "schemaVersion": 99,
              "sources": ["fx/OrdersGraph.java"],
              "binaries": ["fx/OrdersGraph.class"],
              "resources": ["META-INF/graphmaquina/exports.json"],
              "excludedBinaries": []
            }
            """);

        CodegenException failure = assertThrows(CodegenException.class, () -> ManifestCodec.readOwned(file));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertEquals(unsupportedSchema(file), failure.getMessage());
    }

    /** An index of {@code compilation} with an empty model and no annotation type. */
    private static ExportIndex index(CompilationId compilation) {
        return new ExportIndex(2, TOOL, compilation, new GenerationModel(List.of(), List.of()), List.of());
    }

    /** The manifest of {@link #DEMO}, over no dependency, that owns {@code sources}. */
    private static CompileManifest manifest(Path inventory, List<RelativePath> sources) {
        return new CompileManifest(2, TOOL, index(DEMO), List.of(), inventory, sources);
    }

    /**
     * A file that holds the manifest of {@link #DEMO} over {@code inventory} that owns {@link #VALID_SOURCE}, as the
     * codec writes it but with {@code replacement} where it names {@code path}.
     */
    private Path altered(Path inventory, RelativePath path, String replacement) throws IOException {
        Path valid = directory.resolve("valid.json");
        ManifestCodec.writeCompile(valid, manifest(inventory, List.of(VALID_SOURCE)));
        return Files.writeString(directory.resolve("read.json"), Files.readString(valid, StandardCharsets.UTF_8)
            .replace(path.value(), replacement), StandardCharsets.UTF_8);
    }

    /** The machine {@link Fx#ORDERS} with {@code transitions} and {@code peers}. */
    private static GraphDescriptor orders(List<TransitionName> transitions, List<TypeName> peers) {
        return new GraphDescriptor(Fx.ORDERS, Fx.PACKAGE, Fx.RENDERED_ORDER, Fx.STATUS,
            List.of(Fx.NEW, Fx.DONE), Fx.ORDER_TRANSITION, transitions, peers, origin());
    }

    /** The machine {@link #BILLING}, over the state enum of {@link Fx#ORDERS} and a transition enum of its own. */
    private static GraphDescriptor billing() {
        return new GraphDescriptor(BILLING, Fx.PACKAGE, new RenderedType("fx.Invoice"), Fx.STATUS,
            List.of(Fx.NEW, Fx.DONE), new TypeName("fx.BillingTransition"),
            List.of(new TransitionName("ISSUE"), new TransitionName("SETTLE")), List.of(), origin());
    }

    private Path mainSources() {
        return Folder.PROJECT.in(directory).resolve("src/main/java");
    }

    private Path requestFile() {
        return RequestFile.GENERATION.in(directory);
    }

    private Path compileFile() {
        return directory.resolve("compile.json");
    }

    /** Writes {@code file} as the request of {@link #DEMO} for one source root, over no classpath. */
    private void writeDemoRequest(Path file) throws IOException {
        ManifestCodec.writeRequest(file, new GenerationRequest(Folder.PROJECT.in(directory),
            List.of(Folder.SRC.in(Folder.PROJECT.in(directory))), List.of(), Folder.GENERATED.in(directory),
            Folder.PROCESSOR.in(directory), Folder.CLASSES.in(directory), Folder.WORK.in(directory), DEMO));
    }

    /** A request whose outputs, but for {@code sourcesOutput}, are the directories a Gradle build gives them. */
    private GenerationRequest buildRequest(List<Path> sources, List<Path> classpath, Path sourcesOutput,
            CompilationId compilation) {
        return new GenerationRequest(Folder.PROJECT.in(directory), sources, classpath, sourcesOutput,
            directory.resolve("build/generated-sources/graphmaquina-processor"),
            directory.resolve("build/classes/java/main"), directory.resolve("build/graphmaquina"), compilation);
    }

    /** Where a Gradle build has the generated sources written. */
    private Path generatedSources() {
        return directory.resolve("build/generated-sources/graphmaquina");
    }

    /** What the codec says of {@code file}, a document that is not strict JSON for {@code reason}. */
    private static String malformed(Path file, String reason) {
        return "malformed JSON in " + file + ": " + reason;
    }

    /** What the codec says of {@code file}, a document of schema 99. */
    private static String unsupportedSchema(Path file) {
        return "unsupported schemaVersion 99 in " + file + "; expected 2";
    }

    /** The JSON object {@code file} holds, its arrays in the order the document spells them. */
    private static JsonObject parse(Path file) throws IOException {
        return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    /** The strings of {@code array}, in the order the document spells them. */
    private static List<String> strings(JsonArray array) {
        List<String> values = new ArrayList<>();
        for (JsonElement element : array) {
            values.add(element.getAsString());
        }
        return values;
    }

    /** The string member {@code name} of each object of {@code array}, in the order the document spells them. */
    private static List<String> memberValues(JsonArray array, String name) {
        List<String> values = new ArrayList<>();
        for (JsonElement element : array) {
            values.add(element.getAsJsonObject().get(name).getAsString());
        }
        return values;
    }

    /** The key of the graphs in the model of an index. */
    private static final String GRAPHS = "graphs";
    /** The key of the graphs themselves, and the coordinates of an origin. */
    private static final Set<String> KEYS_LEFT_OUT = Set.of(GRAPHS, "path", "line", "column");

    /**
     * The member names of the graph objects of a written index, from its {@code graphs} key to its {@code symbols}
     * key, in the order the document spells them and without the {@code path}, {@code line} and {@code column} of an
     * origin.
     */
    private static List<String> members(String json) {
        List<String> names = new ArrayList<>();
        Matcher matcher = Pattern.compile("\"([a-zA-Z]+)\":").matcher(
            json.substring(json.indexOf("\"graphs\""), json.indexOf("\"symbols\"")));
        while (matcher.find()) {
            if (!KEYS_LEFT_OUT.contains(matcher.group(1))) {
                names.add(matcher.group(1));
            }
        }
        return names;
    }
}
