package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.annotation.internal.DiagnosticCode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The names a companion writes where the application has types of the same name: a type nothing can hide is written so
 * that javac reads the right one, and the companion compiles and runs; one that is hidden however it is written is
 * refused as {@code SG603} at the facade.
 */
class CompanionNamesTest {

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
        Map<String, String> sources = TypedFixtures.graph("""
                @DocsGraph.Definition(initial = DRAFT, terminals = PUBLISHED,
                    state = DocRefs.Status.class, id = DocRefs.Id.class)
                @DocsGraph.StatePolicy(state = DRAFT, otherwise = "a draft is submitted")
                @DocsGraph.StatePolicy(state = REVIEW, otherwise = "a review is published")
                @DocsGraph.Transition(id = SUBMIT, from = DRAFT, to = REVIEW)
                @DocsGraph.Transition(id = PUBLISH, from = REVIEW, to = PUBLISHED)
                @DocsGraph.Transition(id = RETURN, from = REVIEW, to = REVIEW, gate = true)
                """, """
                    @DocsGraph.Check(id = RETURN)
                    io.github.graphmaquina.api.Eligibility<Doc, DocStatus, DocTransition> canReturn(Doc doc, \
                Verdict verdict);
                """);

        assertHidden(sources);
    }

    @Test
    void sg603AnInputOnlyAChoiceTakes() {
        assertHidden(TypedChoiceGenerationTest.choosing(TypedChoiceGenerationTest.choice("{REJECT, APPROVE}",
                "Outcome<Doc, DocStatus, DocTransition>", "review(Doc doc, Verdict verdict)")));
    }

    /** The parameter of {@code graph(...)} that takes the host is named {@code doc}, so its lambdas name another. */
    @Test
    void aHostNamedLikeTheEntityRuns() throws ReflectiveOperationException {
        Map<String, String> sources = TypedFixtures.minimal();
        sources.put("hooks.Doc", """
                package hooks;
                import io.github.graphmaquina.annotation.GraphHook;
                public final class Doc {
                    private String seen = "nothing";
                    @GraphHook public void notified(fx.Doc doc) { seen = doc.id() + " " + doc.status(); }
                    public String seen() { return seen; }
                }
                """);
        sources.put("fx.Docs", sources.get("fx.Docs").replace("action = DocActionsRefs.Publish.class)",
                "action = DocActionsRefs.Publish.class, afterCommit = hooks.DocRefs.Notified.class)"));
        sources.put("fx.Consumer", CONSUMER.formatted("hooks.Doc", "hooks.Doc", "new DocActions(), host"));

        assertEquals("doc PUBLISHED", run(sources));
    }

    @Test
    void aStaticHostNamedLikeTheCompanionRuns() throws ReflectiveOperationException {
        Map<String, String> sources = TypedFixtures.minimal();
        sources.put("other.DocsRuntime", """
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
        sources.put("fx.Docs", sources.get("fx.Docs").replace("DocActionsRefs.Publish.class",
                "other.DocsRuntimeRefs.Publish.class"));
        sources.put("fx.Consumer", CONSUMER.formatted("other.DocsRuntime", "other.DocsRuntime", ""));

        assertEquals("doc", run(sources));
    }

    /** The simple name is ambiguous in the companion, which inherits both types, so it never writes it. */
    @Test
    void anEnumWhoseNameTheFacadeInheritsTwiceIsWrittenQualified() {
        Map<String, String> sources = TypedFixtures.minimal();
        sources.remove("fx.DocStatus");
        sources.put("fx.Stages", "package fx;\npublic interface Stages { enum DocStatus { DRAFT, PUBLISHED } }\n");
        sources.put("fx.Legacy", "package fx;\npublic interface Legacy { enum DocStatus { OLD } }\n");
        sources.put("fx.Doc", sources.get("fx.Doc").replace("DocStatus", "Stages.DocStatus"));
        sources.put("fx.DocActions", sources.get("fx.DocActions").replace("DocStatus", "Stages.DocStatus"));
        sources.put("fx.Docs", sources.get("fx.Docs")
                .replace("import static fx.DocStatus.*;", "import static fx.Stages.DocStatus.*;")
                .replace("Doc, DocStatus, DocTransition>", "Doc, Stages.DocStatus, DocTransition>")
                .replace("DocTransition> {", "DocTransition>, Stages, Legacy {"));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertTrue(result.success(), result.describe());
    }

    /** Refuses {@code sources}, whose facade takes an {@code external.Verdict} beside a type {@code fx.external}. */
    private static void assertHidden(Map<String, String> sources) {
        sources.put("external.Verdict", "package external;\npublic record Verdict(boolean accepted) { }\n");
        sources.put("fx.external", "package fx;\npublic final class external { }\n");
        sources.put("fx.Docs", sources.get("fx.Docs").replaceFirst("import static",
                "import external.Verdict;\nimport static"));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(List.of(HIDDEN.formatted("Verdict")), result.errors(), result.describe());
    }

    private static Object run(Map<String, String> sources) throws ReflectiveOperationException {
        Compilation.Result result = Compilation.compileTyped(sources);
        assertTrue(result.success(), result.describe());
        return result.load("fx.Consumer").getMethod("run").invoke(null);
    }
}
