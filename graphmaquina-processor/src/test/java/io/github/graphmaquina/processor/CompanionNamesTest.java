package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The names a companion writes where the application has types of the same name: a type nothing can hide is written so
 * that javac reads the right one, and the companion compiles and runs; one that is hidden however it is written is
 * refused as {@code SG603} at the facade.
 */
class CompanionNamesTest {

    private static final TypeName HOST_NAMED_DOC = new TypeName("hooks.Doc");
    private static final TypeName HOST_NAMED_DOCS_RUNTIME = new TypeName("other.DocsRuntime");

    /** Publishes one document and answers what its host saw. */
    private static final String CONSUMER = """
            package fx;
            import io.github.graphmaquina.runtime.StateMachines;
            public final class Consumer {
                public static String run() {
                    %s host = new %s();
                    Docs docs = new DocsRuntime(StateMachines.from(DocsRuntime.graph(%s))
                            .state(Doc::status, Doc::status).build());
                    docs.publish(new Doc());
                    return host.seen();
                }
            }
            """;

    /** What {@code SG603} says of a type of the package {@code external} beside the type {@code fx.external}. */
    private static final String HIDDEN = "[" + DiagnosticCode.SG603 + "] the companion DocsRuntime of fx.Docs writes"
            + " external.%s, but in its scope external names the type fx.external, not a package: rename that type or"
            + " the package external";

    @Test
    void sg603AnInputOnlyTheCheckOfAGateTakes() {
        Map<TypeName, String> sources = TypedFixtures.graph(new FacadeHeader("""
                @DocsGraph.Definition(initial = DRAFT, terminals = PUBLISHED,
                    state = DocRefs.Status.class, id = DocRefs.Id.class)
                @DocsGraph.StatePolicy(state = DRAFT, otherwise = "a draft is submitted")
                @DocsGraph.StatePolicy(state = REVIEW, otherwise = "a review is published")
                @DocsGraph.Transition(id = SUBMIT, from = DRAFT, to = REVIEW)
                @DocsGraph.Transition(id = PUBLISH, from = REVIEW, to = PUBLISHED)
                @DocsGraph.Transition(id = RETURN, from = REVIEW, to = REVIEW, gate = true)
                """), new FacadeMembers("""
                    @DocsGraph.Check(id = RETURN)
                    io.github.graphmaquina.api.Eligibility<Doc, DocStatus, DocTransition> canReturn(Doc doc, \
                Verdict verdict);
                """));

        assertHidden(sources);
    }

    @Test
    void sg603AnInputOnlyAChoiceTakes() {
        assertHidden(TypedChoiceGenerationTest.choosing(TypedChoiceGenerationTest.choice(
                TypedChoiceGenerationTest.Answer.OUTCOME, "review(Doc doc, Verdict verdict)",
                TypedChoiceGenerationTest.REJECT, TypedChoiceGenerationTest.APPROVE)));
    }

    /** The parameter of {@code graph(...)} that takes the host is named {@code doc}, so its lambdas name another. */
    @Test
    void aHostNamedLikeTheEntityRuns() throws ReflectiveOperationException {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(HOST_NAMED_DOC, """
                package hooks;
                import io.github.graphmaquina.annotation.GraphHook;
                public final class Doc {
                    private String seen = "nothing";
                    @GraphHook public void notified(fx.Doc doc) { seen = doc.id() + " " + doc.status(); }
                    public String seen() { return seen; }
                }
                """);
        sources.put(FxTypes.DOCS, Fixtures.withPublishElements(sources.get(FxTypes.DOCS),
                ", afterCommit = hooks.DocRefs.Notified.class"));
        sources.put(FxTypes.CONSUMER, CONSUMER.formatted(HOST_NAMED_DOC, HOST_NAMED_DOC,
                "new DocActions(), host"));

        assertEquals("doc PUBLISHED", run(sources));
    }

    @Test
    void aStaticHostNamedLikeTheCompanionRuns() throws ReflectiveOperationException {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(HOST_NAMED_DOCS_RUNTIME, """
                package other;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.TransitionContext;
                public final class DocsRuntime {
                    private static String seen = "nothing";
                    @GraphAction public static ActionOutcome publish(\
                TransitionContext<fx.Doc, fx.DocStatus, fx.DocTransition> context) {
                        seen = context.entity().id();
                        return ActionOutcome.ok();
                    }
                    public String seen() { return seen; }
                }
                """);
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace(FacadeTexts.PUBLISH_MARKER,
                "other.DocsRuntimeRefs.Publish.class"));
        sources.put(FxTypes.CONSUMER, CONSUMER.formatted(HOST_NAMED_DOCS_RUNTIME,
                HOST_NAMED_DOCS_RUNTIME, ""));

        assertEquals("doc", run(sources));
    }

    /** The simple name is ambiguous in the companion, which inherits both types, so it never writes it. */
    @Test
    void anEnumWhoseNameTheFacadeInheritsTwiceIsWrittenQualified() {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.remove(FxTypes.DOC_STATUS);
        sources.put(new TypeName("fx.Stages"),
                "package fx;\npublic interface Stages { enum DocStatus { DRAFT, PUBLISHED } }\n");
        sources.put(new TypeName("fx.Legacy"), "package fx;\npublic interface Legacy { enum DocStatus { OLD } }\n");
        sources.put(FxTypes.DOC, sources.get(FxTypes.DOC).replace("DocStatus", "Stages.DocStatus"));
        sources.put(FxTypes.DOC_ACTIONS, sources.get(FxTypes.DOC_ACTIONS).replace("DocStatus", "Stages.DocStatus"));
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS)
                .replace("import static fx.DocStatus.*;", "import static fx.Stages.DocStatus.*;")
                .replace("Doc, DocStatus, DocTransition>", "Doc, Stages.DocStatus, DocTransition>")
                .replace("DocTransition> {", "DocTransition>, Stages, Legacy {"));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertTrue(result.success(), result.describe());
    }

    /** Refuses {@code sources}, whose facade takes an {@code external.Verdict} beside a type {@code fx.external}. */
    private static void assertHidden(Map<TypeName, String> sources) {
        sources.put(FxTypes.VERDICT, "package external;\npublic record Verdict(boolean accepted) { }\n");
        sources.put(new TypeName("fx.external"), "package fx;\npublic final class external { }\n");
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replaceFirst("import static",
                "import external.Verdict;\nimport static"));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(List.of(HIDDEN.formatted("Verdict")), result.errors(), result.describe());
    }

    private static Object run(Map<TypeName, String> sources) throws ReflectiveOperationException {
        Compilation.Result result = Compilation.compileTyped(sources);
        assertTrue(result.success(), result.describe());
        return result.run(FxTypes.CONSUMER);
    }
}
