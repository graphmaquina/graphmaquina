package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.DocGraphs.docStates;
import static io.github.graphmaquina.fixtures.Keys.DOCS;
import static io.github.graphmaquina.runtime.Role.FIRST;
import static io.github.graphmaquina.runtime.Role.SECOND;
import static io.github.graphmaquina.runtime.Role.THIRD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.dsl.GraphBuilder;
import io.github.graphmaquina.dsl.TransitionBuilder;
import io.github.graphmaquina.fixtures.CellChains;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.fixtures.Sneaky;
import io.github.graphmaquina.name.HookName;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The post-commit scopes of a thread: a commit reports to every scope open around it, compared as the commit log
 * compares entities; an identity that throws as a scope indexes it fails only the lookups of that identity; a scope
 * closes as the innermost open one; and a scope whose closing a StackOverflowError interrupted after its first store,
 * which marks it closed, takes no more reports and is dropped by the next scope the thread opens or closes, so it
 * neither grows nor makes the closing of the scope around it throw. A real overflow, wherever it strikes while scopes
 * open and close, leaves none open. A registry whose graphs have no automatic edge opens none for a call, and one with
 * an automatic edge opens one, which a hook of the call sees open.
 */
class PostCommitScopeTest {

    private static final long STACK = 256 * 1024;

    /**
     * An identity whose hashCode throws.
     *
     * @param value the id
     */
    record Touchy(String value) {
        /** Identified by its number, which the id writes after {@code t}. */
        Touchy(int number) {
            this("t" + number);
        }


        @Override
        public int hashCode() {
            throw new IllegalStateException("no hash for " + value);
        }
    }

    /** Opens a scope inside each scope it opened, closing each as a post-commit does, until the stack overflows. */
    private static void nest() {
        PostCommitScope scope = PostCommitScope.open();
        try {
            nest();
        } finally {
            scope.closed = true;
            scope.close();
        }
    }

    private static EntityRef ref(Role role) {
        return new EntityRef(DOCS, role.id(), role.doc(DocStatus.DRAFT));
    }

    /** The doc that commits in {@code round}. */
    private static EntityRef ref(int round) {
        return new EntityRef(DOCS, round, new Doc(round, DocStatus.DRAFT));
    }

    /** Each open scope takes the report; one closed before it does not. Entities compare by key and identity. */
    @Test
    void aCommitReportsToEveryOpenScope() {
        PostCommitScope outer = PostCommitScope.open();
        PostCommitScope inner = PostCommitScope.open();
        PostCommitScope.report(List.of(ref(FIRST)));
        inner.close();
        PostCommitScope.report(List.of(ref(SECOND)));
        outer.close();
        PostCommitScope.report(List.of(ref(THIRD)));
        assertEquals(List.of(true, false, true), List.of(inner.movedBelow(ref(FIRST)), inner.movedBelow(ref(SECOND)),
                outer.movedBelow(ref(SECOND))));
        assertEquals(List.of(ref(FIRST), ref(SECOND)), outer.moved());
        assertFalse(outer.movedBelow(ref(THIRD)));
    }

    /**
     * The doc machine with a hook on SUBMIT, in a registry of its own; {@code withAutomaticEdge} marks ARCHIVE
     * automatic, an edge the test never reaches, which is enough for the registry to open a scope for each call.
     */
    private static StateMachine<Doc, DocStatus, DocTransition> docsWatchedBy(
            List<Boolean> seen, boolean withAutomaticEdge) {
        GraphBuilder<Doc, DocStatus, DocTransition> graph = docStates()
                .transition(DocTransition.SUBMIT, DocStatus.DRAFT, DocStatus.REVIEW)
                    .afterCommit(new HookName("seen"), (Doc doc) -> seen.add(PostCommitScope.anyOpen())).endTransition()
                .transition(DocTransition.PUBLISH, DocStatus.REVIEW, DocStatus.PUBLISHED).endTransition();
        TransitionBuilder<Doc, DocStatus, DocTransition> archive =
                graph.transition(DocTransition.ARCHIVE, DocStatus.PUBLISHED, DocStatus.ARCHIVED);
        graph = (withAutomaticEdge ? archive.automatic() : archive).endTransition();
        return MachineRegistry.builder()
                .add(StateMachines.from(graph.build()).state(Doc::status, Doc::setStatus).identity(Doc::id))
                .build()
                .of(DOCS);
    }

    /** The scope is skipped when no graph of the registry has an automatic edge, and opened when one has. */
    @Test
    void aHookSeesAScopeOnlyInARegistryWithAnAutomaticEdge() {
        List<Boolean> without = new ArrayList<>();
        List<Boolean> with = new ArrayList<>();
        docsWatchedBy(without, false).execute(new Doc(1, DocStatus.DRAFT), DocTransition.SUBMIT);
        docsWatchedBy(with, true).execute(new Doc(2, DocStatus.DRAFT), DocTransition.SUBMIT);
        assertEquals(List.of(List.of(false), List.of(true)), List.of(without, with));
        assertFalse(PostCommitScope.anyOpen());
    }

    /** Closing a scope while another one is open inside it is a misuse. */
    @Test
    void aScopeClosesOnlyAsTheInnermostOneOpen() {
        PostCommitScope outer = PostCommitScope.open();
        PostCommitScope inner = PostCommitScope.open();
        IllegalStateException misuse = assertThrows(IllegalStateException.class, outer::close);
        assertEquals("a post-commit scope closes as the innermost one open on its thread", misuse.getMessage());
        inner.close();
        outer.close();
    }

    /**
     * An inner scope marked closed, whose close() never ran, takes no report, and the outer scope still closes; an
     * outermost one left so is dropped when the thread opens its next scope.
     */
    @Test
    void aScopeLeftClosedByAnOverflowIsDropped() {
        PostCommitScope outer = PostCommitScope.open();
        PostCommitScope inner = PostCommitScope.open();
        inner.closed = true;
        PostCommitScope.report(List.of(ref(FIRST)));
        assertEquals(List.of(), inner.moved());
        outer.closed = true;
        outer.close();
        PostCommitScope stale = PostCommitScope.open();
        stale.closed = true;
        PostCommitScope next = PostCommitScope.open();
        PostCommitScope nested = PostCommitScope.open();
        PostCommitScope.report(List.of(ref(SECOND)));
        nested.close();
        next.close();
        assertTrue(next.movedBelow(ref(SECOND)));
        assertEquals(List.of(), stale.moved());
        PostCommitScope last = PostCommitScope.open();
        last.close();
    }

    /**
     * An entry whose identity throws as the scope indexes it is set aside: lookups of other entities answer as before,
     * however often they run, and only a lookup of that identity throws, from its own hashCode.
     */
    @Test
    void anIdentityThatThrowsAsItIsIndexedFailsOnlyItsOwnLookups() {
        Doc doc = new Doc(11, DocStatus.DRAFT);
        PostCommitScope scope = PostCommitScope.open();
        PostCommitScope.report(List.of(new EntityRef(DOCS, new Touchy(1), doc), ref(FIRST)));
        scope.closed = true;
        scope.close();
        assertTrue(scope.movedBelow(ref(FIRST)));
        assertFalse(scope.movedBelow(ref(SECOND)));
        EntityRef touchy = new EntityRef(DOCS, new Touchy(1), doc);
        assertThrows(IllegalStateException.class, () -> scope.movedBelow(touchy));
        assertFalse(scope.movedBelow(ref(THIRD)));
    }

    /**
     * On a thread of a small stack, scopes open inside each other until the stack overflows, in rounds, inside a scope
     * opened first: the overflow, wherever it strikes, in an open, in a close or between them, reaches the round as
     * itself, and the first scope still takes reports and closes as the innermost one open. Where the overflow strikes
     * depends on the JIT, so the rounds prove nothing when they pass by chance; they fail when an overflow leaves a
     * scope open.
     */
    @Test
    void anOverflowWhileScopesOpenOrCloseLeavesNoneOpen() throws InterruptedException {
        Throwable thrown = CellChains.onStack(STACK, () -> {
            for (int round = 0; round < 20; round++) {
                PostCommitScope outer = PostCommitScope.open();
                assertThrows(StackOverflowError.class, PostCommitScopeTest::nest);
                PostCommitScope.report(List.of(ref(round)));
                outer.closed = true;
                outer.close();
                assertTrue(outer.movedBelow(ref(round)));
            }
        });
        assertEquals(null, thrown);
    }

    /**
     * An identity whose hashCode is interrupted.
     *
     * @param value the id
     */
    record Interrupting(String value) {

        @Override
        public int hashCode() {
            throw Sneaky.raise(new InterruptedException("hashing " + value));
        }
    }

    /** The lookup of another entity sets aside the one whose hashCode was interrupted, and keeps the interrupt. */
    @Test
    void anIdentityInterruptedAsAScopeIndexesItLeavesTheThreadInterrupted() {
        PostCommitScope scope = PostCommitScope.open();
        PostCommitScope.report(List.of(new EntityRef(DOCS, new Interrupting("d1"), new Doc(1, DocStatus.DRAFT)),
                ref(SECOND)));
        scope.close();
        assertTrue(scope.movedBelow(ref(SECOND)));
        assertTrue(Thread.interrupted());
        assertFalse(scope.movedBelow(ref(THIRD)));
        assertFalse(Thread.interrupted());
    }
}
