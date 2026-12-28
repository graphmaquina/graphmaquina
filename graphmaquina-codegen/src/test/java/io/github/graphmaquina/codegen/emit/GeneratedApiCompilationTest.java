package io.github.graphmaquina.codegen.emit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.graphmaquina.annotation.internal.VocabularyKind;
import io.github.graphmaquina.codegen.CodegenException;

import io.github.graphmaquina.codegen.fixture.Emission;
import io.github.graphmaquina.codegen.fixture.Folder;
import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.fixture.FxSources;
import io.github.graphmaquina.codegen.fixture.OtherPackages;
import io.github.graphmaquina.codegen.fixture.Refusal;
import io.github.graphmaquina.codegen.fixture.Requests;
import io.github.graphmaquina.codegen.fixture.Unnamed;
import io.github.graphmaquina.codegen.model.GeneratedSource;
import io.github.graphmaquina.codegen.model.SymbolDescriptor;
import io.github.graphmaquina.codegen.name.CompilationId;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SourcePath;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.source.Bootstrap;
import io.github.graphmaquina.codegen.source.SourceFiles;
import io.github.graphmaquina.codegen.source.SourceFiles.JavacCode;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies that the vocabulary and the symbols emitted for a minimal machine compile together with the original
 * sources under the project's own options, and that a value of another machine's enum is rejected by javac
 * itself rather than by the generator.
 */
class GeneratedApiCompilationTest {

    /** An entity of the unnamed package, and the compilation of its own that it is inspected in. */
    private static final TypeName ITEM = new TypeName("Item");
    private static final CompilationId ITEM_COMPILATION = new CompilationId("item");
    /** The compilation of a machine and its peer. */
    private static final CompilationId PEERED = new CompilationId("peered");

    /** The vocabulary generated for {@link Fx#PAGES}. */
    private static final TypeName PAGES_GRAPH = new TypeName("fx.PagesGraph");

    /** An enum that no machine here is over. */
    private static final TypeName OTHER_STATUS = new TypeName("bad.OtherStatus");
    private static final String OTHER_STATUS_SOURCE = "package bad; public enum OtherStatus { NEW }";
    /** A state enum of the unnamed package, named like an annotation of the library. */
    private static final TypeName TIMEOUT = new TypeName("Timeout");
    private static final String TIMEOUT_SOURCE = "public enum Timeout { OPEN, EXPIRED }";

    @TempDir
    Path directory;

    private static final Map<TypeName, String> ORIGINALS = originals();

    private static Map<TypeName, String> originals() {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        sources.put(Fx.DOC_STATUS, FxSources.DOC_STATUS_WITH_A_REVIEW);
        sources.put(Fx.DOC_TRANSITION, FxSources.DOC_TRANSITION);
        sources.put(Fx.DOC, """
            package fx;
            import io.github.graphmaquina.annotation.GraphProperty;
            public class Doc {
                @GraphProperty
                private DocStatus status;
                @GraphProperty
                private String id;
                public DocStatus status() { return status; }
                public void setStatus(DocStatus next) { this.status = next; }
                public String id() { return id; }
            }
            """);
        sources.put(Fx.DOCS, FxSources.DOCS);
        sources.put(Fx.DOC_ACTIONS, """
            package fx;
            import io.github.graphmaquina.annotation.GraphAction;
            import io.github.graphmaquina.annotation.GraphGuard;
            import io.github.graphmaquina.annotation.GraphHook;
            public class DocActions {
                @GraphAction
                public Doc publish(Doc doc) { return doc; }
                @GraphGuard
                public boolean reviewed(Doc doc) { return doc != null; }
                @GraphHook
                public void notified(Doc doc) { }
            }
            """);
        return Map.copyOf(sources);
    }

    /**
     * The originals of {@link #ORIGINALS} with a second machine, {@code fx.Pages}, which {@code fx.Docs} declares as
     * its peer, so the generation also emits the vocabulary of the pair {@code fx.Docs} over it.
     */
    private static Map<TypeName, String> withPeer() {
        Map<TypeName, String> sources = new LinkedHashMap<>(ORIGINALS);
        sources.put(Fx.DOCS, FxSources.DOCS_WITH_A_PEER);
        sources.put(Fx.PAGE_STATUS, FxSources.PAGE_STATUS);
        sources.put(Fx.PAGE_TRANSITION, """
            package fx;
            public enum PageTransition { CLOSE_PAGE }
            """);
        sources.put(Fx.PAGE, """
            package fx;
            public class Page { }
            """);
        sources.put(Fx.PAGES, FxSources.PAGES);
        return sources;
    }

    private static final TypeName DOCS_USAGE = new TypeName("use.DocsUsage");

    /**
     * Applies the annotations emitted for the machine as an application would: {@code Definition} and repeated
     * {@code StatePolicy}, {@code Transition} and {@code Reject} on the type, which javac gathers into their
     * containers, and {@code Transition} on two methods.
     */
    private static final Map<TypeName, String> USAGE = Map.of(DOCS_USAGE, """
        package use;
        import io.github.graphmaquina.annotation.Timeout;
        import io.github.graphmaquina.codegen.fixture.Refusal;
        @fx.DocsGraph.Definition(
                initial = fx.DocStatus.DRAFT,
                terminals = fx.DocStatus.PUBLISHED,
                allowsCycle = {},
                state = fx.DocRefs.Status.class,
                id = fx.DocRefs.Id.class)
        @fx.DocsGraph.StatePolicy(state = fx.DocStatus.DRAFT, otherwise = Refusal.OUT_OF_ORDER)
        @fx.DocsGraph.StatePolicy(state = fx.DocStatus.REVIEW, otherwise = Refusal.OUT_OF_ORDER)
        @fx.DocsGraph.Transition(
                id = fx.DocTransition.SUBMIT,
                from = fx.DocStatus.DRAFT,
                to = fx.DocStatus.REVIEW)
        @fx.DocsGraph.Transition(
                id = fx.DocTransition.PUBLISH,
                from = fx.DocStatus.REVIEW,
                to = fx.DocStatus.PUBLISHED,
                action = fx.DocActionsRefs.Publish.class,
                guards = fx.DocActionsRefs.Reviewed.class)
        @fx.DocsGraph.Reject(
                from = fx.DocStatus.DRAFT,
                transition = fx.DocTransition.PUBLISH,
                reason = Refusal.OUT_OF_ORDER)
        @fx.DocsGraph.Reject(
                from = fx.DocStatus.PUBLISHED,
                transition = fx.DocTransition.SUBMIT,
                reason = Refusal.ALREADY_DONE)
        public interface DocsUsage {

            @fx.DocsGraph.Transition(
                    id = fx.DocTransition.PUBLISH,
                    from = fx.DocStatus.REVIEW,
                    to = fx.DocStatus.PUBLISHED,
                    action = fx.DocActionsRefs.Publish.class,
                    guards = fx.DocActionsRefs.Reviewed.class,
                    onFailure = fx.DocTransition.ARCHIVE,
                    failsOn = java.io.IOException.class,
                    timeout = @Timeout(seconds = 5),
                    afterCommit = fx.DocActionsRefs.Notified.class)
            void publish();

            @fx.DocsGraph.Transition(
                    id = fx.DocTransition.SUBMIT,
                    from = fx.DocStatus.DRAFT,
                    to = fx.DocStatus.REVIEW)
            void review();
        }
        """);

    @Test
    void emitsVocabularyAndSymbolsThatCompileWithTheOriginalSources() {
        List<GeneratedSource> emitted = Emission.of(inspection(), Requests.COMPILATION);
        List<TypeName> names = emitted.stream().map(GeneratedSource::qualifiedName).toList();
        assertEquals(List.of(Fx.DOCS_GRAPH, Fx.DOC_ACTIONS_REFS, Fx.DOC_REFS), names.subList(0, 3));
        assertTrue(names.get(3).value().matches(
                "io\\.github\\.graphmaquina\\.generated\\.bootstrap\\.GraphCompilation[0-9a-f]{16}"),
                names.get(3)::value);
        assertEquals(4, names.size(), names.toString());

        String vocabulary = content(emitted, Fx.DOCS_GRAPH);
        assertTrue(vocabulary.contains("fx.DocStatus initial();"), vocabulary);
        assertTrue(vocabulary.contains("fx.DocTransition id();"), vocabulary);
        assertTrue(vocabulary.contains("fx.DocTransition[] onFailure() default {};"), vocabulary);
        assertTrue(vocabulary.contains("java.lang.Class<? extends io.github.graphmaquina.symbol.ActionSymbol>[] "
                + "action() default {};"), vocabulary);
        assertTrue(vocabulary.contains("java.lang.Class<? extends io.github.graphmaquina.symbol.PropertySymbol> "
                + "state();"), vocabulary);
        assertTrue(vocabulary.contains("java.lang.Class<? extends io.github.graphmaquina.symbol.PropertySymbol> "
                + "id();"), vocabulary);
        assertTrue(vocabulary.contains("java.lang.Class<? extends io.github.graphmaquina.symbol.HookSymbol>[] "
                + "afterCommit() default {};"), vocabulary);
        assertTrue(content(emitted, Fx.DOC_ACTIONS_REFS).contains("public static final class Publish "
                + "implements io.github.graphmaquina.symbol.ActionSymbol {"), content(emitted, Fx.DOC_ACTIONS_REFS));

        SourceFiles.Compilation compilation = compile(emitted, USAGE);
        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
        assertEquals(List.of(), compilation.messages());
    }

    @Test
    void definitionAcceptsTypedHookAndRejectsActionSymbol() {
        List<GeneratedSource> emitted = Emission.of(inspection(), Requests.COMPILATION);
        String usage = USAGE.get(DOCS_USAGE).replace("id = fx.DocRefs.Id.class)",
            "id = fx.DocRefs.Id.class, afterCommit = fx.DocActionsRefs.Notified.class)");
        SourceFiles.Compilation valid = compile(emitted, Map.of(DOCS_USAGE, usage));
        assertTrue(valid.success(), () -> String.valueOf(valid.messages()));
        SourceFiles.Compilation invalid = compile(emitted, Map.of(DOCS_USAGE,
            usage.replace("afterCommit = fx.DocActionsRefs.Notified.class)",
                "afterCommit = fx.DocActionsRefs.Publish.class)")));
        assertFalse(invalid.success());
        assertTrue(invalid.codes().stream().allMatch(JavacCode::isError));
    }

    @Test
    void reportsAValueOfAnotherEnumAsAJavacTypeError() {
        List<GeneratedSource> emitted = Emission.of(inspection(), Requests.COMPILATION);
        SourceFiles.Compilation compilation = compile(emitted, Map.of(
                OTHER_STATUS, OTHER_STATUS_SOURCE,
                new TypeName("bad.WrongEnum"), """
                    package bad;
                    @fx.DocsGraph.StatePolicy(state = bad.OtherStatus.NEW,
                        otherwise = io.github.graphmaquina.codegen.fixture.Refusal.OUT_OF_ORDER)
                    public interface WrongEnum {}
                    """));

        assertFalse(compilation.success(), () -> String.valueOf(compilation.messages()));
        assertTrue(compilation.codes().stream().allMatch(JavacCode::isError),
                () -> String.valueOf(compilation.codes()));
        assertTrue(compilation.messages().stream().noneMatch(message -> message.contains("SG5")),
                () -> String.valueOf(compilation.messages()));
    }

    /**
     * The vocabulary writes the canonical name of the enum, so it compiles over an enum the machine itself nests, whose
     * constants the annotations on that very machine take, and over one of the machine's package named like an
     * annotation the vocabulary nests or like a type of {@code java.lang}.
     */
    @Test
    void compilesAReasonEnumOfTheFacadeAndOnesNamedLikeAnotherTypeOfTheVocabulary() {
        String constants = " implements io.github.graphmaquina.api.RejectionReason { OUT_OF_ORDER }";
        for (TypeName reasons : List.of(Fx.DOCS.member(new SimpleName("Refusal")), new TypeName("fx.Reject"),
                new TypeName("fx.StatePolicy"), new TypeName("fx.String"))) {
            boolean nested = reasons.declaringType().equals(Fx.DOCS);
            Map<TypeName, String> originals = new LinkedHashMap<>(ORIGINALS);
            originals.put(Fx.DOCS, """
                package fx;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                @GenerateGraphApi(reasons = %1$s.class)
                @DocsGraph.StatePolicy(state = DocStatus.DRAFT, otherwise = %1$s.OUT_OF_ORDER)
                @DocsGraph.Reject(
                    from = DocStatus.DRAFT,
                    transition = DocTransition.PUBLISH,
                    reason = %1$s.OUT_OF_ORDER)
                public interface Docs extends Machine<Doc, DocStatus, DocTransition> { %2$s }
                """.formatted(reasons, nested ? "enum Refusal" + constants : ""));
            if (!nested) {
                originals.put(reasons, "package fx; public enum " + reasons.simpleName() + constants);
            }
            CompilationId fixture = new CompilationId("reasons-" + reasons.simpleName());
            Path root = directory.resolve(fixture.value());
            List<Path> files = new ArrayList<>(SourceFiles.write(root, originals));
            files.addAll(write(Folder.GENERATED.in(root), Emission.of(inspect(fixture, originals), fixture)));

            SourceFiles.Compilation compilation = SourceFiles.compileStrict(files, Folder.CLASSES.in(root));
            assertTrue(compilation.success(), () -> reasons + ": " + compilation.messages());
        }
    }

    /** The two elements that give a reason are of the enum the marker of the machine names. */
    @Test
    void typesTheReasonsOfAMachineByTheEnumItsMarkerNames() {
        String vocabulary = content(Emission.of(inspection(), Requests.COMPILATION), Fx.DOCS_GRAPH);

        String reason = Refusal.class.getName();
        List<String> policy = AnnotationHeader.declaration(vocabulary, Fx.STATE_POLICY);
        assertTrue(policy.contains(reason + " otherwise();"), policy::toString);
        List<String> rejection = AnnotationHeader.declaration(vocabulary, Fx.REJECT);
        assertTrue(rejection.contains(reason + " reason();"), rejection::toString);
    }

    /**
     * A policy and a rejection take a constant of the enum their machine names: a text, or a constant of the enum of
     * another machine, is the one error javac reports.
     */
    @Test
    void leavesAReasonThatIsNoConstantOfTheEnumOfTheMachineToJavac() {
        List<GeneratedSource> emitted = Emission.of(inspection(), Requests.COMPILATION);
        SourceFiles.Compilation correct = compile(emitted, refusing(Reason.OF_THE_MACHINE, Reason.OF_THE_MACHINE));
        assertTrue(correct.success(), () -> String.valueOf(correct.messages()));

        for (Reason wrong : List.of(Reason.TEXT, Reason.OF_ANOTHER_MACHINE)) {
            for (Map<TypeName, String> usage : List.of(refusing(wrong, Reason.OF_THE_MACHINE),
                    refusing(Reason.OF_THE_MACHINE, wrong))) {
                SourceFiles.Compilation compilation = compile(emitted, usage);
                assertEquals(List.of(JavacCode.INCOMPATIBLE_TYPES), compilation.codes(),
                        () -> usage + " reports " + compilation.messages());
            }
        }
    }

    /** The reasons a policy and a rejection are tried with, each as a source writes it. */
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    private enum Reason {

        OF_THE_MACHINE("io.github.graphmaquina.codegen.fixture.Refusal.OUT_OF_ORDER"),
        OF_ANOTHER_MACHINE("bad.OtherRefusal.OUT_OF_ORDER"),
        TEXT("\"review it first\"");

        private final String text;
    }

    /** A policy whose {@code otherwise} is {@code policy} and a rejection whose {@code reason} is {@code rejection}. */
    private static Map<TypeName, String> refusing(Reason policy, Reason rejection) {
        return Map.of(
                new TypeName("bad.OtherRefusal"), """
                    package bad;
                    public enum OtherRefusal implements io.github.graphmaquina.api.RejectionReason { OUT_OF_ORDER }
                    """,
                OtherPackages.TYPED_USAGE, """
                    package use;
                    @fx.DocsGraph.StatePolicy(state = fx.DocStatus.DRAFT, otherwise = %s)
                    @fx.DocsGraph.Reject(from = fx.DocStatus.DRAFT, transition = fx.DocTransition.PUBLISH, reason = %s)
                    public interface TypedUsage {}
                    """.formatted(policy.text, rejection.text));
    }

    /**
     * The generator takes any enum, and that it holds reasons is javac's to say: an enum that does not implement
     * {@code RejectionReason} is the one error it reports, on the marker that names it.
     */
    @Test
    void leavesAReasonEnumThatDoesNotImplementRejectionReasonToJavac() {
        CompilationId fixture = new CompilationId("reasonless");
        Map<TypeName, String> originals = new LinkedHashMap<>(ORIGINALS);
        originals.put(new TypeName("fx.Excuse"), "package fx; public enum Excuse { LATE }");
        originals.put(Fx.DOCS, """
            package fx;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.api.Machine;
            @GenerateGraphApi(reasons = Excuse.class)
            public interface Docs extends Machine<Doc, DocStatus, DocTransition> {}
            """);
        List<GeneratedSource> emitted = Emission.of(inspect(fixture, originals), fixture);
        List<Path> files = new ArrayList<>(SourceFiles.write(directory.resolve(fixture.value()), originals));
        files.addAll(write(Folder.GENERATED.in(directory), emitted));

        SourceFiles.Compilation compilation = SourceFiles.compileStrict(files, Folder.CLASSES.in(directory));

        assertEquals(List.of(JavacCode.INCOMPATIBLE_TYPES), compilation.codes(),
                () -> String.valueOf(compilation.messages()));
        assertEquals(4L, compilation.diagnostics().get(0).getLineNumber());
        assertTrue(compilation.diagnostics().get(0).getSource().getName().endsWith("Docs.java"));
    }

    /** A package whose second segment is upper-case: legal Java that no canonical name can be split by hand. */
    private static final Map<TypeName, String> UPPER_CASE_PACKAGE = Map.of(
        new TypeName("com.Acme.docs.DocStatus"), """
            package com.Acme.docs;
            public enum DocStatus { DRAFT, PUBLISHED }
            """,
        OtherPackages.ACME_TRANSITION, """
            package com.Acme.docs;
            public enum DocTransition { SUBMIT, PUBLISH, ARCHIVE }
            """,
        new TypeName("com.Acme.docs.Doc"), """
            package com.Acme.docs;
            import io.github.graphmaquina.annotation.GraphProperty;
            public class Doc {
                @GraphProperty
                private DocStatus status;
                public DocStatus status() { return status; }
            }
            """,
        new TypeName("com.Acme.docs.Docs"), """
            package com.Acme.docs;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.api.Machine;
            @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
            public interface Docs extends Machine<Doc, DocStatus, DocTransition> {}
            """,
        new TypeName("com.Acme.docs.DocActions"), """
            package com.Acme.docs;
            import io.github.graphmaquina.annotation.GraphAction;
            public class DocActions {
                @GraphAction
                public Doc publish(Doc doc) { return doc; }
            }
            """);

    @Test
    void keepsTheDeclaredPackageOfAFacadeWhoseSegmentsAreNotAllLowerCase() {
        Path sources = Folder.SOURCES.in(directory);
        SourceFiles.write(sources, UPPER_CASE_PACKAGE);
        Bootstrap.Inspection inspection = Bootstrap.read(Requests.of(directory, sources, Requests.COMPILATION));
        List<GeneratedSource> emitted = Emission.of(inspection, Requests.COMPILATION);

        TypeName vocabulary = new TypeName("com.Acme.docs.DocsGraph");
        TypeName actionsRefs = new TypeName("com.Acme.docs.DocActionsRefs");
        assertEquals(List.of(vocabulary, actionsRefs, new TypeName("com.Acme.docs.DocRefs")),
                emitted.stream().map(GeneratedSource::qualifiedName)
                        .filter((TypeName name) -> name.value().startsWith("com.")).toList());
        assertTrue(content(emitted, vocabulary).startsWith("package com.Acme.docs;\n"), content(emitted, vocabulary));
        assertTrue(content(emitted, actionsRefs).startsWith("package com.Acme.docs;\n"),
                content(emitted, actionsRefs));

        List<Path> files = new ArrayList<>(SourceFiles.write(sources, UPPER_CASE_PACKAGE));
        files.addAll(SourceFiles.write(Folder.USAGE.in(directory), Map.of(new TypeName("use.AcmeUsage"), """
            package use;
            @com.Acme.docs.DocsGraph.Definition(
                    initial = com.Acme.docs.DocStatus.DRAFT,
                    state = com.Acme.docs.DocRefs.Status.class,
                    id = com.Acme.docs.DocRefs.Status.class)
            @com.Acme.docs.DocsGraph.Transition(
                    id = com.Acme.docs.DocTransition.PUBLISH,
                    from = com.Acme.docs.DocStatus.DRAFT,
                    to = com.Acme.docs.DocStatus.PUBLISHED,
                    action = com.Acme.docs.DocActionsRefs.Publish.class)
            public interface AcmeUsage {}
            """)));
        List<Path> generated = write(Folder.GENERATED.in(directory), emitted);
        files.addAll(generated);
        assertTrue(generated.contains(directory.resolve("generated/com/Acme/docs/DocsGraph.java")),
                generated.toString());

        SourceFiles.Compilation compilation = SourceFiles.compileStrict(files, Folder.CLASSES.in(directory));
        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
        assertEquals(List.of(), compilation.messages());
    }

    @Test
    void compilesNormalizedNestedHostsAndMembersWithoutChangingTheirMetadata() {
        Map<TypeName, String> originals = Map.of(new TypeName("fx.Outer_Host"), """
            package fx;
            import io.github.graphmaquina.annotation.*;
            import io.github.graphmaquina.api.Machine;
            public class Outer_Host {
                public enum Status { NEW, DONE }
                public enum Transition_id { PROCESS }
                public static class Entity {
                    @GraphProperty public String _id;
                    @GraphProperty public Status current_state;
                }
                public static class HTTP_actions {
                    @GraphAction public void Process(Entity entity) {}
                    @GraphGuard public boolean has_title(Entity entity) { return true; }
                }
                @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                public interface Ticket_machine extends Machine<Entity, Status, Transition_id> {}
            }
            """);
        Path root = Folder.SOURCES.in(directory);
        List<Path> files = new ArrayList<>(SourceFiles.write(root, originals));
        CompilationId fixture = new CompilationId("normalized");
        Bootstrap.Inspection inspection = Bootstrap.read(Requests.of(directory, root, fixture));
        List<GeneratedSource> emitted = Emission.of(inspection, fixture);
        assertTrue(emitted.stream().allMatch(source -> !source.qualifiedName().value().contains("_")));
        assertTrue(inspection.model().symbols().stream()
                .allMatch(symbol -> !symbol.qualifiedName().value().contains("_")));
        assertEquals(emitted, Emission.of(inspection, fixture));
        assertTrue(content(emitted, new TypeName("fx.OuterHostHTTPActionsRefs")).contains("member = \"has_title\""));
        files.addAll(write(Folder.GENERATED.in(directory), emitted));
        files.addAll(SourceFiles.write(Folder.USAGE.in(directory), Map.of(Fx.USAGE, """
            package fx;
            @OuterHostTicketMachineGraph.Definition(initial = Outer_Host.Status.NEW,
                id = OuterHostEntityRefs.Id.class, state = OuterHostEntityRefs.CurrentState.class)
            @OuterHostTicketMachineGraph.Transition(id = Outer_Host.Transition_id.PROCESS,
                from = Outer_Host.Status.NEW, to = Outer_Host.Status.DONE,
                action = OuterHostHTTPActionsRefs.Process.class,
                guards = OuterHostHTTPActionsRefs.HasTitle.class)
            public interface Usage {}
            """)));
        SourceFiles.Compilation compilation = SourceFiles.compileStrict(files, Folder.CLASSES.in(directory));
        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
    }

    @Test
    void compilesSymbolsWhoseNamesShadowTheGeneratorMetadataAndCategoryTypes() {
        Map<TypeName, String> originals = Map.of(new TypeName("fx.Actions"), """
            package fx;
            import io.github.graphmaquina.annotation.*;
            public class Actions {
                @GraphAction public void ActionSymbol() {}
                @GraphGuard public boolean GuardSymbol() { return true; }
                @GraphHook public void HookSymbol() {}
                @GraphCondition public boolean ConditionSymbol() { return true; }
                @GraphLookup public java.util.Optional<Object> LookupSymbol(Object child) {
                    return java.util.Optional.empty();
                }
                @GraphProperty public String PropertySymbol;
                @GraphAction public void GeneratedSymbol() {}
                @GraphAction public void SymbolKind() {}
            }
            """);
        Path root = Folder.SOURCES.in(directory);
        List<Path> files = new ArrayList<>(SourceFiles.write(root, originals));
        CompilationId fixture = new CompilationId("shadowed-imports");
        Bootstrap.Inspection inspection = Bootstrap.read(Requests.of(directory, root, fixture));
        List<GeneratedSource> emitted = Emission.of(inspection, fixture);
        assertEquals(List.of("ActionSymbol", "ConditionSymbol", "GeneratedSymbol", "GuardSymbol", "HookSymbol",
            "LookupSymbol", "PropertySymbol", "SymbolKind"),
            inspection.model().symbols().stream().map((SymbolDescriptor symbol) -> symbol.member().value()).toList());
        String references = content(emitted, new TypeName("fx.ActionsRefs"));
        assertTrue(references.contains("@io.github.graphmaquina.annotation.internal"
            + ".GeneratedSymbol(host = fx.Actions.class, member = \"LookupSymbol\", kinds = io.github.graphmaquina"
            + ".annotation.internal.SymbolKind.LOOKUP)\n    public static final class LookupSymbol implements"
            + " io.github.graphmaquina.symbol.LookupSymbol {"), references);
        files.addAll(write(Folder.GENERATED.in(directory), emitted));
        files.addAll(SourceFiles.write(Folder.USAGE.in(directory), Map.of(Fx.USAGE, """
            package fx;
            public class Usage {
                Class<? extends io.github.graphmaquina.symbol.ActionSymbol> action = ActionsRefs.ActionSymbol.class;
                Class<? extends io.github.graphmaquina.symbol.ActionSymbol> metadata = \
            ActionsRefs.GeneratedSymbol.class;
                Class<? extends io.github.graphmaquina.symbol.ActionSymbol> kind = ActionsRefs.SymbolKind.class;
                Class<? extends io.github.graphmaquina.symbol.GuardSymbol> guard = ActionsRefs.GuardSymbol.class;
                Class<? extends io.github.graphmaquina.symbol.HookSymbol> hook = ActionsRefs.HookSymbol.class;
                Class<? extends io.github.graphmaquina.symbol.ConditionSymbol> condition = \
            ActionsRefs.ConditionSymbol.class;
                Class<? extends io.github.graphmaquina.symbol.LookupSymbol> lookup = ActionsRefs.LookupSymbol.class;
                Class<? extends io.github.graphmaquina.symbol.PropertySymbol> property = \
            ActionsRefs.PropertySymbol.class;
            }
            """)));
        SourceFiles.Compilation compilation = SourceFiles.compileStrict(files, Folder.CLASSES.in(directory));
        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
    }

    /**
     * A type of the machine's own package shadows the {@code java.lang} type of the same simple name inside the
     * vocabulary generated there, so the vocabulary spells every name it does not declare itself qualified.
     */
    @Test
    void compilesTheVocabularyOfAPackageThatDeclaresClassStringAndThrowable() {
        Map<TypeName, String> originals = Map.of(
                new TypeName("school.Class"), """
                    package school;
                    import io.github.graphmaquina.annotation.GraphProperty;
                    public class Class {
                        public enum Phase { PLANNED, RUNNING }
                        public enum Step { START }
                        @GraphProperty
                        private Phase phase;
                        @GraphProperty
                        private java.lang.String id;
                        public Phase phase() { return phase; }
                        public java.lang.String id() { return id; }
                    }
                    """,
                new TypeName("school.String"), "package school; public final class String {}",
                new TypeName("school.Throwable"), "package school; public final class Throwable {}",
                new TypeName("school.Classes"), """
                    package school;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    public interface Classes extends Machine<school.Class, school.Class.Phase, school.Class.Step> {}
                    """);
        Path root = Folder.SOURCES.in(directory);
        List<Path> files = new ArrayList<>(SourceFiles.write(root, originals));
        CompilationId fixture = new CompilationId("school");
        Bootstrap.Inspection inspection = Bootstrap.read(Requests.of(directory, root, fixture));
        files.addAll(write(Folder.GENERATED.in(directory), Emission.of(inspection, fixture)));
        files.addAll(SourceFiles.write(Folder.USAGE.in(directory), Map.of(new TypeName("use.ClassesUsage"), """
            package use;
            @school.ClassesGraph.Definition(initial = school.Class.Phase.PLANNED,
                state = school.ClassRefs.Phase.class, id = school.ClassRefs.Id.class)
            @school.ClassesGraph.StatePolicy(state = school.Class.Phase.PLANNED,
                otherwise = io.github.graphmaquina.codegen.fixture.Refusal.OUT_OF_ORDER)
            @school.ClassesGraph.Transition(id = school.Class.Step.START, from = school.Class.Phase.PLANNED,
                to = school.Class.Phase.RUNNING, failsOn = java.io.IOException.class)
            @school.ClassesGraph.Reject(from = school.Class.Phase.RUNNING, transition = school.Class.Step.START,
                reason = io.github.graphmaquina.codegen.fixture.Refusal.ALREADY_DONE)
            public interface ClassesUsage {}
            """)));

        SourceFiles.Compilation compilation = SourceFiles.compileStrict(files, Folder.CLASSES.in(directory));
        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
    }

    /**
     * The pair vocabulary of machines {@code Retention} and {@code Policy} is named {@code RetentionPolicy}, a
     * simple name an import of the vocabulary's own unit would already claim; no unit generated in the machines'
     * package imports anything.
     */
    @Test
    void compilesAWatchVocabularyNamedLikeAnAnnotationTypeOfTheJdk() {
        Map<TypeName, String> originals = Map.of(
                Fx.DOC, "package fx; public class Doc { public enum Status { A } public enum Step { GO } }",
                new TypeName("fx.Policy"), """
                    package fx;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    public interface Policy extends Machine<Doc, Doc.Status, Doc.Step> {}
                    """,
                new TypeName("fx.Retention"), """
                    package fx;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.annotation.GraphPeers;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    @GraphPeers(Policy.class)
                    public interface Retention extends Machine<Doc, Doc.Status, Doc.Step> {}
                    """);
        Path root = Folder.SOURCES.in(directory);
        List<Path> files = new ArrayList<>(SourceFiles.write(root, originals));
        CompilationId fixture = new CompilationId("retention");
        Bootstrap.Inspection inspection = Bootstrap.read(Requests.of(directory, root, fixture));
        List<GeneratedSource> emitted = Emission.of(inspection, fixture);
        assertTrue(emitted.stream()
            .anyMatch((GeneratedSource source) -> source.qualifiedName().equals(new TypeName("fx.RetentionPolicy"))));
        files.addAll(write(Folder.GENERATED.in(directory), emitted));

        SourceFiles.Compilation compilation = SourceFiles.compileStrict(files, Folder.CLASSES.in(directory));
        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
        assertTrue(emitted.stream().filter((GeneratedSource source) -> source.qualifiedName().value().startsWith("fx."))
            .noneMatch((GeneratedSource source) -> source.content().contains("\nimport ")),
            () -> emitted.stream().map(GeneratedSource::content).toList().toString());
    }

    /**
     * A type of the unnamed package can only be named by its simple name, which a type nested in the generated
     * unit shadows inside that unit, whatever the generator writes. Such a name is refused at its declaration.
     */
    @Test
    void refusesANameOfTheUnnamedPackageThatAGeneratedNestedTypeShadows() {
        CompilationId ofTickets = new CompilationId("tickets");
        Bootstrap.Inspection tickets = inspect(ofTickets, Map.of(
                Unnamed.DOC, "public class Doc {}",
                TIMEOUT, TIMEOUT_SOURCE,
                new TypeName(Fx.TRANSITION.simpleName().value()), "public enum Transition { EXPIRE }",
                Unnamed.TICKETS, """
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    public interface Tickets extends Machine<Doc, Timeout, Transition> {}
                    """));
        CodegenException vocabulary =
                assertThrows(CodegenException.class, () -> Emission.of(tickets, ofTickets));
        assertEquals(DiagnosticCode.SG603, vocabulary.code());
        assertEquals("the vocabulary TicketsGraph cannot name the transition type Transition of Tickets: inside it,"
                + " Transition means its own nested type TicketsGraph.Transition", vocabulary.getMessage());
        assertEquals(new SourcePath("tickets/Tickets.java"), vocabulary.location().orElseThrow().path());

        Bootstrap.Inspection item = inspect(ITEM_COMPILATION, Map.of(ITEM, """
                import io.github.graphmaquina.annotation.GraphProperty;
                public class Item {
                    @GraphProperty
                    private int item;
                    public int getItem() { return item; }
                }
                """));
        CodegenException container =
                assertThrows(CodegenException.class, () -> Emission.of(item, ITEM_COMPILATION));
        assertEquals(DiagnosticCode.SG603, container.code());
        assertEquals("the references container ItemRefs cannot name its host Item: inside it, Item means its own"
                + " nested type ItemRefs.Item", container.getMessage());
        assertEquals(new SourcePath("item/Item.java"), container.location().orElseThrow().path());
        assertEquals(3L, container.location().orElseThrow().line());
    }

    /**
     * The same holds inside the vocabulary of a pair, whose sub-machine annotations are nested types too: a
     * transition enum of the unnamed package named {@code Exit} cannot be named inside {@code DocsPages}, where
     * {@code Exit} means the annotation an exit is written with.
     */
    @Test
    void refusesANameOfTheUnnamedPackageThatASubmachineAnnotationOfAPairShadows() {
        assertEmissionIsRefusedAtTheDeclaration(new CompilationId("pair"), Map.of(
                Unnamed.DOC, "/** Fixture type for the nested Exit name collision. */ public class Doc {}",
                new TypeName("Page"),
                    "/** Fixture type for the nested Exit name collision. */ public class Page {}",
                new TypeName("Status"),
                    "/** Fixture type for the nested Exit name collision. */ public enum Status { OPEN, DONE }",
                new TypeName("Exit"),
                    "/** Fixture type for the nested Exit name collision. */ public enum Exit { CLOSE }",
                new TypeName("PageStatus"),
                    "/** Fixture type for the nested Exit name collision. */ public enum PageStatus"
                            + " { OPEN, DONE }",
                new TypeName("PageStep"),
                    "/** Fixture type for the nested Exit name collision. */ public enum PageStep { FINISH }",
                Unnamed.DOCS, """
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.annotation.GraphPeers;
                    import io.github.graphmaquina.api.Machine;
                    /** A facade used to check the nested Exit name collision. */
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    @GraphPeers(Pages.class)
                    public interface Docs extends Machine<Doc, Status, Exit> {}
                    """,
                Unnamed.PAGES, """
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    /** A facade used to check the nested Exit name collision. */
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    public interface Pages extends Machine<Page, PageStatus, PageStep> {}
                    """),
                "the pair vocabulary DocsPages cannot name the transition type Exit of Docs: inside it, Exit"
                + " means its own nested type DocsPages.Exit",
                new SourcePath("pair/Docs.java"));
    }

    /**
     * A type the generator creates in a package is a top-level type there, in scope inside every unit generated in
     * that package, so it obscures a package of the same name (JLS 6.4.2). A name whose first segment is one of them
     * is refused at its declaration: an enum of package {@code DocsGraph} inside {@code fx.DocsGraph}, a peer of
     * that package inside the pair vocabulary {@code fx.DocsPages}, and a host of package {@code DocRefs} inside its
     * own container {@code DocRefs.DocRefs}.
     */
    @Test
    void refusesANameThatATypeGeneratedInTheSamePackageObscures() {
        assertEmissionIsRefusedAtTheDeclaration(new CompilationId("vocabulary"), Map.of(
                new TypeName("DocsGraph.Doc"),
                    "package DocsGraph; public class Doc { public enum Status { DRAFT } public enum Step { GO } }",
                Fx.DOCS, """
                    package fx;
                    import DocsGraph.Doc;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    public interface Docs extends Machine<Doc, Doc.Status, Doc.Step> {}
                    """),
                "the vocabulary DocsGraph cannot name the state type DocsGraph.Doc.Status of fx.Docs: inside it,"
                + " DocsGraph means the type fx.DocsGraph generated in package fx",
                new SourcePath("vocabulary/fx/Docs.java"));

        assertEmissionIsRefusedAtTheDeclaration(new CompilationId("pair"), Map.of(
                new TypeName("DocsGraph.Page"),
                    "package DocsGraph; public class Page { public enum Status { OPEN } public enum Step { GO } }",
                new TypeName("DocsGraph.Pages"), """
                    package DocsGraph;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    public interface Pages extends Machine<Page, Page.Status, Page.Step> {}
                    """,
                Fx.DOC, FxSources.DOC_WITH_ENUMS,
                Fx.DOCS, """
                    package fx;
                    import DocsGraph.Pages;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.annotation.GraphPeers;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    @GraphPeers(Pages.class)
                    public interface Docs extends Machine<Doc, Doc.Status, Doc.Step> {}
                    """),
                "the pair vocabulary DocsPages cannot name the peer machine DocsGraph.Pages: inside it,"
                + " DocsGraph means the type fx.DocsGraph generated in package fx",
                new SourcePath("pair/fx/Docs.java"));

        assertEmissionIsRefusedAtTheDeclaration(new CompilationId("host"), Map.of(new TypeName("DocRefs.Doc"), """
                package DocRefs;
                import io.github.graphmaquina.annotation.GraphAction;
                public class Doc {
                    @GraphAction
                    public void archive(Object doc) {}
                }
                """),
                "the references container DocRefs cannot name its host DocRefs.Doc: inside it, DocRefs means the type"
                + " DocRefs.DocRefs generated in package DocRefs", new SourcePath("host/DocRefs/Doc.java"));
    }

    /**
     * The machine itself is one of the names its vocabulary writes, so a facade of the unnamed package named like an
     * annotation of the vocabulary is refused as its enums are.
     */
    @Test
    void refusesAMachineOfTheUnnamedPackageNamedLikeAnAnnotationOfItsVocabulary() {
        assertEmissionIsRefusedAtTheDeclaration(new CompilationId("choice"), Map.of(new TypeName("Choice"), """
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                public interface Choice extends Machine<String, Thread.State, java.time.DayOfWeek> {}
                """),
                "the vocabulary ChoiceGraph cannot name the machine Choice: inside it, Choice means its own nested"
                + " type ChoiceGraph.Choice",
                new SourcePath("choice/Choice.java"));
    }

    /** So is a reason enum of the unnamed package named like one, and one of a package named like one. */
    @Test
    void refusesAReasonEnumWhoseNameAnAnnotationOfTheVocabularyTakesOver() {
        String constants = " implements io.github.graphmaquina.api.RejectionReason { LATE }";
        assertEmissionIsRefusedAtTheDeclaration(new CompilationId("rejecting"), Map.of(
                new TypeName("Reject"), "public enum Reject" + constants,
                Unnamed.TICKETS, """
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi(reasons = Reject.class)
                    public interface Tickets extends Machine<String, Thread.State, java.time.DayOfWeek> {}
                    """),
                "the vocabulary TicketsGraph cannot name the reason enum Reject declared by Tickets: inside it, Reject"
                + " means its own nested type TicketsGraph.Reject",
                new SourcePath("rejecting/Tickets.java"));

        assertEmissionIsRefusedAtTheDeclaration(new CompilationId("checking"), Map.of(
                new TypeName("Check.Why"), "package Check; public enum Why" + constants,
                Fx.DOCS, """
                    package fx;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi(reasons = Check.Why.class)
                    public interface Docs extends Machine<Object, Thread.State, java.time.DayOfWeek> {}
                    """),
                "the vocabulary DocsGraph cannot name the reason enum Check.Why declared by fx.Docs: inside it, Check"
                + " means its own nested type DocsGraph.Check",
                new SourcePath("checking/fx/Docs.java"));
    }

    /** The pair vocabulary {@code fx.DocsPages} obscures a package of its name inside {@code fx.DocsGraph} too. */
    @Test
    void refusesANameThatThePairVocabularyOfTheSamePackageObscures() {
        Map<TypeName, String> originals = new LinkedHashMap<>(withPeer());
        TypeName phase = new TypeName("DocsPages.Phase");
        originals.put(phase, "package DocsPages; public enum Phase { DRAFT }");
        originals.put(Fx.DOCS, originals.get(Fx.DOCS).replace("DocStatus", phase.value()));

        assertEmissionIsRefusedAtTheDeclaration(new CompilationId("obscured"), originals,
                "the vocabulary DocsGraph cannot name the state type DocsPages.Phase of fx.Docs: inside it, DocsPages"
                + " means the type fx.DocsPages generated in package fx",
                new SourcePath("obscured/fx/Docs.java"));
    }

    /** The member whose type takes the name of the host is the one to rename, wherever its container lists it. */
    @Test
    void anchorsTheRefusalOfAHostAtTheMemberThatShadowsItsName() {
        Bootstrap.Inspection inspection = inspect(ITEM_COMPILATION, Map.of(ITEM, """
                import io.github.graphmaquina.annotation.GraphProperty;
                public class Item {
                    @GraphProperty
                    private int amount;
                    @GraphProperty
                    private int item;
                    public int getAmount() { return amount; }
                    public int getItem() { return item; }
                }
                """));

        CodegenException refused =
                assertThrows(CodegenException.class, () -> Emission.of(inspection, ITEM_COMPILATION));

        assertEquals("the references container ItemRefs cannot name its host Item: inside it, Item means its own"
                + " nested type ItemRefs.Item", refused.getMessage());
        assertEquals(5L, refused.location().orElseThrow().line());
    }

    /** A peer named {@code Graph} gives the pair the very name of its owner's vocabulary, {@code fx.DocsGraph}. */
    @Test
    void refusesAPairVocabularyNamedLikeTheVocabularyOfItsOwner() {
        Map<TypeName, String> originals = new LinkedHashMap<>(withPeer());
        originals.put(Fx.DOCS, originals.get(Fx.DOCS).replace("Pages.class", "Graph.class"));
        originals.put(new TypeName("fx.Graph"),
                originals.remove(Fx.PAGES).replace("interface Pages", "interface Graph"));

        assertEmissionIsRefusedAtTheDeclaration(new CompilationId("claimed"), originals,
                "the generated type fx.DocsGraph is claimed by the machine fx.Docs and by the peer fx.Graph declared by"
                + " fx.Docs",
                new SourcePath("claimed/fx/Docs.java"));
    }

    /** A name of the unnamed package that no generated type shadows still names the application's own type. */
    @Test
    void compilesAVocabularyOfTheUnnamedPackageWhoseStateEnumIsNamedTimeout() {
        Map<TypeName, String> originals = Map.of(
                Unnamed.DOC, """
                    import io.github.graphmaquina.annotation.GraphProperty;
                    public class Doc {
                        @GraphProperty
                        private Timeout status;
                        @GraphProperty
                        private String id;
                        public Timeout status() { return status; }
                        public String id() { return id; }
                    }
                    """,
                TIMEOUT, TIMEOUT_SOURCE,
                new TypeName("Move"), "public enum Move { EXPIRE }",
                Unnamed.TICKETS, """
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    public interface Tickets extends Machine<Doc, Timeout, Move> {}
                    """);
        CompilationId fixture = new CompilationId("timeout");
        List<Path> files = new ArrayList<>(SourceFiles.write(directory.resolve(fixture.value()), originals));
        files.addAll(write(Folder.GENERATED.in(directory),
                Emission.of(inspect(fixture, originals), fixture)));
        files.addAll(SourceFiles.write(Folder.USAGE.in(directory), Map.of(new TypeName("TicketsUsage"), """
                @TicketsGraph.Definition(initial = Timeout.OPEN, terminals = Timeout.EXPIRED,
                    state = DocRefs.Status.class, id = DocRefs.Id.class)
                @TicketsGraph.Transition(id = Move.EXPIRE, from = Timeout.OPEN, to = Timeout.EXPIRED,
                    timeout = @io.github.graphmaquina.annotation.Timeout(seconds = 5))
                public interface TicketsUsage {}
                """)));

        SourceFiles.Compilation compilation = SourceFiles.compileStrict(files, Folder.CLASSES.in(directory));
        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
    }

    @Test
    void rejectsInvalidNormalizedMachineNamesWithTheirSourceLocation() {
        Path root = Folder.SOURCES.in(directory);
        SourceFiles.write(root, Map.of(Fx.UNNAMEABLE, FxSources.UNNAMEABLE));
        CompilationId fixture = new CompilationId("invalid");
        Bootstrap.Inspection inspection = Bootstrap.read(Requests.of(directory, root, fixture));
        CodegenException failure = assertThrows(CodegenException.class,
                () -> Emission.of(inspection, fixture));
        assertEquals(DiagnosticCode.SG603, failure.code());
        assertEquals(new SourcePath("sources/fx/_1machine.java"), failure.location().orElseThrow().path());
        assertTrue(failure.getMessage().contains("_1machine"), failure.getMessage());
    }

    /** The annotations of both machine vocabularies and of the vocabulary of the pair they form. */
    @Test
    void namesEveryGeneratedAnnotationAndContainerCanonically() {
        assertEquals(List.of(Fx.AUTOMATIC_ORDER, Fx.AUTOMATIC_ORDERS,
                Fx.CHECK, Fx.CHOICE,
                Fx.DEFINITION, Fx.RECOVERY,
                Fx.REJECT, Fx.REJECTS,
                Fx.STATE_POLICIES, Fx.STATE_POLICY,
                Fx.TRANSITION, Fx.TRANSITIONS,
                new TypeName("fx.DocsPages.Exit"), new TypeName("fx.DocsPages.Submachine"),
                new TypeName("fx.DocsPages.Submachines"), new TypeName("fx.DocsPages.Watch"),
                new TypeName("fx.DocsPages.Watches"), new TypeName("fx.DocsPages.When"),
                new TypeName("fx.PagesGraph.AutomaticOrder"), new TypeName("fx.PagesGraph.AutomaticOrders"),
                new TypeName("fx.PagesGraph.Check"), new TypeName("fx.PagesGraph.Choice"),
                new TypeName("fx.PagesGraph.Definition"), new TypeName("fx.PagesGraph.Recovery"),
                new TypeName("fx.PagesGraph.Reject"), new TypeName("fx.PagesGraph.Rejects"),
                new TypeName("fx.PagesGraph.StatePolicies"), new TypeName("fx.PagesGraph.StatePolicy"),
                new TypeName("fx.PagesGraph.Transition"), new TypeName("fx.PagesGraph.Transitions")),
                ApiEmitter.annotationTypes(inspect(PEERED, withPeer()).model()).stream().sorted().toList());
    }

    /**
     * The processor routes on these markers, so each annotation must carry the kind it was emitted for, in both
     * machine vocabularies and in the vocabulary of the pair they form.
     */
    @Test
    void marksEveryAnnotationWithTheVocabularyKindItDeclares() {
        Map<TypeName, VocabularyKind> kinds = new TreeMap<>();
        for (GeneratedSource source : Emission.of(inspect(PEERED, withPeer()), PEERED)) {
            putVocabularyKindsOfTheAnnotations(source, kinds);
        }

        Map<TypeName, VocabularyKind> expected = new TreeMap<>();
        for (TypeName vocabulary : List.of(Fx.DOCS_GRAPH, PAGES_GRAPH)) {
            expected.put(vocabulary.member(new SimpleName("Definition")), VocabularyKind.DEFINITION);
            expected.put(vocabulary.member(new SimpleName("StatePolicy")), VocabularyKind.STATE_POLICY);
            expected.put(vocabulary.member(new SimpleName("StatePolicies")), VocabularyKind.STATE_POLICIES);
            expected.put(vocabulary.member(new SimpleName("Transition")), VocabularyKind.TRANSITION);
            expected.put(vocabulary.member(new SimpleName("Transitions")), VocabularyKind.TRANSITIONS);
            expected.put(vocabulary.member(new SimpleName("Recovery")), VocabularyKind.RECOVERY);
            expected.put(vocabulary.member(new SimpleName("Reject")), VocabularyKind.REJECT);
            expected.put(vocabulary.member(new SimpleName("Rejects")), VocabularyKind.REJECTS);
            expected.put(vocabulary.member(new SimpleName("Check")), VocabularyKind.CHECK);
            expected.put(vocabulary.member(new SimpleName("Choice")), VocabularyKind.CHOICE);
            expected.put(vocabulary.member(new SimpleName("AutomaticOrder")), VocabularyKind.AUTOMATIC_ORDER);
            expected.put(vocabulary.member(new SimpleName("AutomaticOrders")), VocabularyKind.AUTOMATIC_ORDERS);
        }
        expected.put(Fx.DOCS_PAGES.member(new SimpleName("Watch")), VocabularyKind.WATCH);
        expected.put(Fx.DOCS_PAGES.member(new SimpleName("Watches")), VocabularyKind.WATCHES);
        expected.put(Fx.DOCS_PAGES.member(new SimpleName("When")), VocabularyKind.WHEN);
        expected.put(Fx.DOCS_PAGES.member(new SimpleName("Submachine")), VocabularyKind.SUBMACHINE);
        expected.put(Fx.DOCS_PAGES.member(new SimpleName("Submachines")), VocabularyKind.SUBMACHINES);
        expected.put(Fx.DOCS_PAGES.member(new SimpleName("Exit")), VocabularyKind.EXIT);
        assertEquals(expected, kinds);
    }

    /**
     * Every file a user opens is exactly the one pinned under {@code generated-sources/} in the test resources, its
     * documentation, blank lines and indentation included: the carrier of the compilation, the vocabulary of each
     * machine and of the pair one declares, and the references of a host of properties and of a host of methods.
     */
    @Test
    void emitsExactlyThePinnedSources() throws IOException {
        List<GeneratedSource> emitted = Emission.of(inspect(Requests.SOURCES, withPeer()),
                Requests.COMPILATION);

        assertEquals(List.of(Fx.DOCS_GRAPH, Fx.DOCS_PAGES, PAGES_GRAPH,
                Fx.DOC_ACTIONS_REFS, Fx.DOC_REFS,
                new TypeName("io.github.graphmaquina.generated.bootstrap.GraphCompilation11e7278e55bb676d")),
                emitted.stream().map(GeneratedSource::qualifiedName).toList());
        for (GeneratedSource source : emitted) {
            assertEquals(pinned(source.qualifiedName()), source.content(), source.qualifiedName()::value);
        }
    }

    /**
     * The two type errors the generated vocabulary must leave to javac: a state constant where a transition
     * identifier belongs and a foreign machine's constant in {@code from}. The same declaration written correctly
     * compiles.
     */
    @Test
    void refusesAStateConstantAsATransitionIdentifierAndAForeignConstantInFrom() {
        List<GeneratedSource> emitted = Emission.of(inspection(), Requests.COMPILATION);
        SourceFiles.Compilation correct =
                compile(emitted, Map.of(OtherPackages.TYPED_USAGE, typedUsage(Constant.IDENTIFIER, Constant.STATE)));
        assertTrue(correct.success(), () -> String.valueOf(correct.messages()));

        SourceFiles.Compilation stateAsIdentifier =
                compile(emitted, Map.of(OtherPackages.TYPED_USAGE, typedUsage(Constant.STATE, Constant.STATE)));
        assertFalse(stateAsIdentifier.success());
        assertTrue(stateAsIdentifier.codes().stream().allMatch(JavacCode::isError),
            () -> String.valueOf(stateAsIdentifier.codes()));

        SourceFiles.Compilation foreignFrom = compile(emitted, Map.of(
            OTHER_STATUS, OTHER_STATUS_SOURCE,
            OtherPackages.TYPED_USAGE, typedUsage(Constant.IDENTIFIER, Constant.FOREIGN_STATE)));
        assertFalse(foreignFrom.success());
        assertTrue(foreignFrom.codes().stream().allMatch(JavacCode::isError),
            () -> String.valueOf(foreignFrom.codes()));
    }

    /** The constants an edge is tried with, each as a source names it. */
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    private enum Constant {

        IDENTIFIER("fx.DocTransition.SUBMIT"),
        STATE(Fx.DOC_STATUS + "." + Fx.DRAFT),
        /** A state of another machine. */
        FOREIGN_STATE("bad.OtherStatus.NEW");

        private final String text;
    }

    /** The source of {@link OtherPackages#TYPED_USAGE}, whose one edge, identified by {@code id}, leaves {@code from}. */
    private static String typedUsage(Constant id, Constant from) {
        return """
            package use;
            @fx.DocsGraph.Transition(id = %s, from = %s, to = fx.DocStatus.REVIEW)
            public interface TypedUsage {}
            """.formatted(id.text, from.text);
    }

    /** The text pinned for the generated type {@code type}. */
    private static String pinned(TypeName type) throws IOException {
        String resource = "/generated-sources/" + type + ".java.txt";
        try (InputStream in = GeneratedApiCompilationTest.class.getResourceAsStream(resource)) {
            assertNotNull(in, "nothing is pinned at " + resource);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private Bootstrap.Inspection inspection() {
        Path sources = Folder.SOURCES.in(directory);
        SourceFiles.write(sources, ORIGINALS);
        return Bootstrap.read(Requests.of(directory, sources, Requests.COMPILATION));
    }

    /** Writes {@code originals} under a source root named after {@code compilation} and inspects them. */
    private Bootstrap.Inspection inspect(CompilationId compilation, Map<TypeName, String> originals) {
        Path sources = directory.resolve(compilation.value());
        SourceFiles.write(sources, originals);
        return Bootstrap.read(Requests.of(directory, sources, compilation));
    }

    /**
     * Asserts that emitting the vocabularies of the project {@code originals}, inspected under the root {@code id}, is
     * refused with {@code SG603} and {@code message} at the declaration in the file {@code path}.
     */
    private void assertEmissionIsRefusedAtTheDeclaration(CompilationId id, Map<TypeName, String> originals,
            String message, SourcePath path) {
        Bootstrap.Inspection inspection = inspect(id, originals);
        CodegenException failure = assertThrows(CodegenException.class, () -> Emission.of(inspection, id));
        assertEquals(DiagnosticCode.SG603, failure.code());
        assertEquals(message, failure.getMessage());
        assertEquals(path, failure.location().orElseThrow().path());
    }

    /** Puts in {@code kinds}, by qualified name, the vocabulary kind of each annotation {@code source} declares. */
    private static void putVocabularyKindsOfTheAnnotations(GeneratedSource source,
            Map<TypeName, VocabularyKind> kinds) {
        String kindPrefix = "VocabularyKind.";
        Optional<VocabularyKind> kind = Optional.empty();
        for (String line : source.content().lines().map(String::strip).toList()) {
            int marker = line.indexOf(kindPrefix);
            Optional<AnnotationHeader> declared = AnnotationHeader.of(line);
            if (marker >= 0) {
                kind = Optional.of(VocabularyKind.valueOf(
                        line.substring(marker + kindPrefix.length(), line.lastIndexOf(')'))));
            } else if (kind.isPresent() && declared.isPresent()) {
                kinds.put(source.qualifiedName().member(declared.get().name()), kind.get());
                kind = Optional.empty();
            }
        }
    }

    private SourceFiles.Compilation compile(List<GeneratedSource> emitted, Map<TypeName, String> usage) {
        List<Path> files = new ArrayList<>(SourceFiles.write(Folder.SOURCES.in(directory), ORIGINALS));
        files.addAll(SourceFiles.write(Folder.USAGE.in(directory), usage));
        files.addAll(write(Folder.GENERATED.in(directory), emitted));
        return SourceFiles.compileStrict(files, Folder.CLASSES.in(directory));
    }

    @SneakyThrows
    private static List<Path> write(Path root, List<GeneratedSource> emitted) {
        List<Path> written = new ArrayList<>();
        for (GeneratedSource source : emitted) {
            Path file = SourceFiles.source(root, source.qualifiedName());
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.content(), StandardCharsets.UTF_8);
            written.add(file);
        }
        return written;
    }

    private static String content(List<GeneratedSource> emitted, TypeName type) {
        return emitted.stream().filter((GeneratedSource source) -> source.qualifiedName().equals(type)).findFirst()
                .orElseThrow().content();
    }
}
