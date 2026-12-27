package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.TypeName;
import java.util.Map;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Source fixtures for the default afterCommit hook tests: a small Docs machine whose Definition and publish
 * operation take the hook declarations they are given, the Recorder host of the default hook and a Library set
 * that holds the machine.
 */
final class DefaultHookFixtures {

    /** The default hook the {@code Definition} declares, by the element that declares it. */
    @Getter
    @RequiredArgsConstructor
    enum DefaultHook {

        OMITTED(""),
        EMPTY(", afterCommit = {}"),
        PERSIST(", afterCommit = RecorderRefs.Persist.class"),
        NOTIFIED(", afterCommit = DocActionsRefs.Notified.class"),
        PERSIST_TWICE(", afterCommit = {RecorderRefs.Persist.class, RecorderRefs.Persist.class}"),

        /** A class that is no generated symbol, which the test adds to the sources. */
        FAKE(", afterCommit = Fake.class");

        private final String element;
    }

    /** What the edge of {@code PUBLISH} declares after its action. */
    @Getter
    @RequiredArgsConstructor
    enum EdgeElements {

        NONE(""),
        EMPTY_HOOK(", afterCommit = {}"),
        NOTIFIED(", afterCommit = DocActionsRefs.Notified.class"),
        NOTIFIED_TWICE(", afterCommit = {DocActionsRefs.Notified.class, DocActionsRefs.Notified.class}"),
        NOTIFIED_AND_FAILURE_ROUTE(", afterCommit = DocActionsRefs.Notified.class, onFailure = RETURN"),
        GUARD(", guards = DocActionsRefs.Approved.class"),

        /** Two guards of one member name, the second of a host the test adds to the sources. */
        GUARDS_OF_ONE_NAME(", guards = {DocActionsRefs.Approved.class, ReviewsRefs.Approved.class}");

        private final String elements;
    }

    private DefaultHookFixtures() { }

    static Map<TypeName, String> sources(DefaultHook defaultHook, EdgeElements publish) {
        Map<TypeName, String> sources = TypedFixtures.graph("""
            @DocsGraph.Definition(initial = DRAFT, terminals = PUBLISHED, allowsCycle = REVIEW,
                state = DocRefs.Status.class, id = DocRefs.Id.class%s)
            @DocsGraph.StatePolicy(state = DRAFT, otherwise = "review first")
            @DocsGraph.StatePolicy(state = REVIEW, otherwise = "publish or return")
            @DocsGraph.Transition(id = RETURN, from = REVIEW, to = DRAFT)
            """.formatted(defaultHook.element()), """
                @DocsGraph.Transition(id = SUBMIT, from = DRAFT, to = REVIEW)
                Outcome<Doc, DocStatus, DocTransition> submit(Doc doc);
                @DocsGraph.Transition(id = PUBLISH, from = REVIEW, to = PUBLISHED,
                    action = DocActionsRefs.Publish.class%s)
                Outcome<Doc, DocStatus, DocTransition> publish(Doc doc);
            """.formatted(publish.elements()));
        sources.put(FxTypes.RECORDER, """
            package fx;
            import io.github.graphmaquina.annotation.GraphHook;
            public final class Recorder {
                @GraphHook public void persist(Doc doc) { }
            }
            """);
        sources.put(FxTypes.LIBRARY, Fixtures.DOCS_LIBRARY);
        return sources;
    }
}
