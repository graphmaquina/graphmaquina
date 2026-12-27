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
        EMPTY(EdgeElements.EMPTY_HOOK.elements()),
        PERSIST(", afterCommit = RecorderRefs.Persist.class"),
        NOTIFIED(FacadeTexts.NOTIFIED_HOOK),
        PERSIST_TWICE(", afterCommit = {RecorderRefs.Persist.class, RecorderRefs.Persist.class}"),

        /** A class that is no generated symbol, which the test adds to the sources. */
        FAKE(", afterCommit = Fake.class");

        private final String element;
    }

    private DefaultHookFixtures() { }

    static Map<TypeName, String> sources(DefaultHook defaultHook, EdgeElements publish) {
        Map<TypeName, String> sources = TypedFixtures.graph(TypedFixtures.REVIEW_CYCLE_HEADER.replace(
            FacadeTexts.ID_PROPERTY, FacadeTexts.ID_PROPERTY + defaultHook.element()),
            TypedFixtures.operations(publish));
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
