package io.github.graphmaquina.api;

import static io.github.graphmaquina.fixtures.DocParts.PERSIST_HOOK;
import static io.github.graphmaquina.fixtures.DocStatus.DRAFT;
import static io.github.graphmaquina.fixtures.DocStatus.REVIEW;
import static io.github.graphmaquina.fixtures.DocTransition.SUBMIT;
import static io.github.graphmaquina.fixtures.FlowSamples.HIDDEN_NOTE;
import static io.github.graphmaquina.fixtures.FlowSamples.NOTE_TEXT;
import static io.github.graphmaquina.fixtures.SharedTexts.NULL_FLOW;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.internal.UnboundFlow;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * A commit context is a record of the committed hop and the call's flow. Its five-argument constructor gives a flow
 * that belongs to no call, so a hook can be called by hand, in a unit test, and what it wrote read back. Two contexts
 * are equal when their components are, the flow included.
 */
class CommitContextTest {

    private static CommitContext<DocStatus, DocTransition> submitted() {
        return new CommitContext<>(DRAFT, SUBMIT, REVIEW, TransitionKind.MOVE, false);
    }

    @Test
    void theFiveArgumentConstructorGivesAFlowThatBelongsToNoCall() {
        CommitContext<DocStatus, DocTransition> context = submitted();
        assertInstanceOf(UnboundFlow.class, context.flow());
        assertEquals(Set.of(), context.flow().keys());
        assertEquals(Optional.empty(), context.flow().entity());
    }

    @Test
    void theCanonicalConstructorKeepsTheFlowItIsGiven() {
        FlowContext flow = new UnboundFlow();
        assertSame(flow, new CommitContext<>(DRAFT, SUBMIT, REVIEW, TransitionKind.MOVE, false, flow).flow());
    }

    @Test
    void aHookCalledByHandWritesToTheFlowOfItsContext() {
        HookRef<Doc, DocStatus, DocTransition> hook = new HookRef<>(PERSIST_HOOK,
                (Doc doc, CommitContext<DocStatus, DocTransition> commit) ->
                        commit.flow().put(HIDDEN_NOTE, doc.id() + ":" + commit.to()));
        CommitContext<DocStatus, DocTransition> context = submitted();
        hook.run(new Doc(1, REVIEW), context);
        assertEquals(Optional.of("1:REVIEW"), context.flow().get(HIDDEN_NOTE));
    }

    @Test
    void twoContextsAreEqualWhenTheirMetadataAndTheirFlowsAre() {
        CommitContext<DocStatus, DocTransition> first = submitted();
        CommitContext<DocStatus, DocTransition> second = submitted();
        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        first.flow().put(HIDDEN_NOTE, NOTE_TEXT);
        assertNotEquals(first, second);
        second.flow().put(HIDDEN_NOTE, NOTE_TEXT);
        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertNotEquals(submitted(), new CommitContext<>(DRAFT, SUBMIT, REVIEW, TransitionKind.MOVE, true));
    }

    @Test
    void aNullFlowIsRefused() {
        NullPointerException refused = assertThrows(NullPointerException.class,
                () -> new CommitContext<>(DRAFT, SUBMIT, REVIEW, TransitionKind.MOVE, false, null));
        assertEquals(NULL_FLOW, refused.getMessage());
    }
}
