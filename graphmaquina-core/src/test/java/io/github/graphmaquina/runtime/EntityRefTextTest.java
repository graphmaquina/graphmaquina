package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.DocGraphs.docStates;
import static io.github.graphmaquina.fixtures.DocParts.SUBMIT_ACTION;
import static io.github.graphmaquina.fixtures.DocStatus.ARCHIVED;
import static io.github.graphmaquina.fixtures.DocStatus.DRAFT;
import static io.github.graphmaquina.fixtures.DocStatus.PUBLISHED;
import static io.github.graphmaquina.fixtures.DocStatus.REVIEW;
import static io.github.graphmaquina.fixtures.DocTransition.ARCHIVE;
import static io.github.graphmaquina.fixtures.DocTransition.PUBLISH;
import static io.github.graphmaquina.fixtures.DocTransition.SUBMIT;
import static io.github.graphmaquina.fixtures.Keys.DOCS;
import static io.github.graphmaquina.fixtures.SharedTexts.BROKEN_TO_STRING;
import static io.github.graphmaquina.fixtures.SharedTexts.UNPRINTABLE;
import static io.github.graphmaquina.fixtures.SharedTexts.UNREACHED;
import static io.github.graphmaquina.fixtures.SharedTexts.toStringThrew;
import static io.github.graphmaquina.runtime.Role.FIRST;
import static io.github.graphmaquina.runtime.Role.ROOT;
import static io.github.graphmaquina.runtime.Role.SECOND;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.error.AmbiguousIdentityException;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import java.io.IOException;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * How an {@link EntityRef} prints: {@code key#id}, the machine key kept whatever the id's {@code toString()} does, so
 * the log lines and the cascade path of a call still name the machine of an entity whose identity cannot be printed,
 * and an {@link AmbiguousIdentityException} prints the identity it names the same way.
 */
class EntityRefTextTest {

    /** An identity that prints whatever its supplier answers or throws. */
    private record Id(Supplier<String> text) {
        @Override
        public String toString() {
            return text.get();
        }
    }

    @SuppressWarnings("unchecked")
    private static <X extends Throwable> void sneaky(Throwable thrown) throws X {
        throw (X) thrown;
    }

    private static EntityRef refOf(Supplier<String> text) {
        return new EntityRef(DOCS, new Id(text), new Doc("1", DRAFT));
    }

    @Test
    void anIdWhoseToStringThrowsPrintsAMarkerAfterTheMachineKey() {
        EntityRef ref = refOf(() -> {
            throw new IllegalStateException(UNPRINTABLE);
        });
        assertEquals("Doc/DocStatus#" + toStringThrew(IllegalStateException.class), ref.toString());
    }

    @Test
    void anIdWhoseToStringThrowsACheckedExceptionPrintsAMarkerToo() {
        EntityRef ref = refOf(() -> {
            EntityRefTextTest.<RuntimeException>sneaky(new IOException(UNPRINTABLE));
            return UNREACHED;
        });
        assertEquals("Doc/DocStatus#" + toStringThrew(IOException.class), ref.toString());
    }

    @Test
    void anIdWhoseToStringAnswersNullPrintsNullAfterTheMachineKey() {
        assertEquals("Doc/DocStatus#null", refOf(() -> null).toString());
    }

    @Test
    void anErrorFromTheIdsToStringPropagates() {
        AssertionError fatal = new AssertionError(BROKEN_TO_STRING);
        EntityRef ref = refOf(() -> {
            throw fatal;
        });
        assertSame(fatal, assertThrows(AssertionError.class, ref::toString));
    }

    @Test
    void anAmbiguousIdentityThatCannotBePrintedStillReachesTheAbortAsItsCause() {
        Doc root = ROOT.doc(DRAFT);
        Doc first = FIRST.doc(REVIEW);
        Doc second = SECOND.doc(REVIEW);
        Id shared = new Id(() -> {
            throw new IllegalStateException(UNPRINTABLE);
        });
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docStates()
                .transition(SUBMIT, DRAFT, REVIEW)
                    .action(SUBMIT_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                        ctx.cascade(DOCS, first, PUBLISH);
                        ctx.cascade(DOCS, second, PUBLISH);
                        return ActionOutcome.ok();
                    })
                    .endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()
                .build();
        try (MachineRegistry registry = MachineRegistry.builder().add(StateMachines.from(graph)
                .state(Doc::status, Doc::setStatus)
                .identity((Doc doc) -> doc == first || doc == second ? shared : doc.id())).build()) {
            TransitionAbortedException thrown = assertThrows(TransitionAbortedException.class,
                    () -> registry.of(DOCS).execute(root, SUBMIT));
            AmbiguousIdentityException ambiguous = assertInstanceOf(AmbiguousIdentityException.class,
                    thrown.getCause());
            assertEquals("two distinct objects with the identity Doc/DocStatus#<toString threw"
                    + " java.lang.IllegalStateException> within the same transaction", ambiguous.getMessage());
        }
    }
}
