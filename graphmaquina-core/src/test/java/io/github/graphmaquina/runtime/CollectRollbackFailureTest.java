package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.DocGraphs.docStates;
import static io.github.graphmaquina.fixtures.DocParts.PUBLISH_ACTION;
import static io.github.graphmaquina.fixtures.DocParts.SUBMIT_ACTION;
import static io.github.graphmaquina.fixtures.DocStatus.ARCHIVED;
import static io.github.graphmaquina.fixtures.DocStatus.DRAFT;
import static io.github.graphmaquina.fixtures.DocStatus.PUBLISHED;
import static io.github.graphmaquina.fixtures.DocStatus.REVIEW;
import static io.github.graphmaquina.fixtures.DocTransition.ARCHIVE;
import static io.github.graphmaquina.fixtures.DocTransition.PUBLISH;
import static io.github.graphmaquina.fixtures.DocTransition.SUBMIT;
import static io.github.graphmaquina.fixtures.FlowSamples.HIDDEN_NOTE;
import static io.github.graphmaquina.fixtures.Keys.DOCS;
import static io.github.graphmaquina.runtime.GivenReasons.ELEMENT_FAILED;
import static io.github.graphmaquina.runtime.Role.CHILD;
import static io.github.graphmaquina.runtime.Role.ELEMENT;
import static io.github.graphmaquina.runtime.Role.FIRST;
import static io.github.graphmaquina.runtime.Role.ROOT;
import static io.github.graphmaquina.runtime.Role.SECOND;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.CascadePolicy;
import io.github.graphmaquina.api.FlowEntry;
import io.github.graphmaquina.api.FlowView;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.StatesWritten;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.fixtures.LibraryLog;
import io.github.graphmaquina.fixtures.LogMark;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * An identity whose hashCode throws while COLLECT rolls an aborted element back stops that rollback, which is then a
 * failure that leaves the cascade like any other: an abort of the step that ran the cascade, which names the cascade
 * and carries what stopped the rollback as its cause, poisons the call in place of the element's abort, which it holds
 * as suppressed, reaches that step's action, and stops every enclosing COLLECT at once. The call aborts with it, and
 * its flow keeps the writes and the hops the stopped rollback had not undone.
 */
class CollectRollbackFailureTest {

    /** What an identity says that cannot be hashed while a collected element is rolled back. */
    private static final String HASH_FAILED = "identity hash failed during rollback";

    /** An identity whose hashCode runs {@link #onHash} once it is armed; it prints by name. */
    @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
    static final class ArmedId {
        private final String name;
        private Runnable onHash = () -> { };

        @Override
        public boolean equals(Object other) {
            return other instanceof ArmedId that && that.name.equals(name);
        }

        @Override
        public int hashCode() {
            onHash.run();
            return name.hashCode();
        }

        @Override
        public String toString() {
            return name;
        }
    }

    @Test
    void anIdentityThatStopsACollectRollbackReachesTheActionAsAnAbortOfTheCascade() {
        Doc root = ROOT.doc(DRAFT);
        Doc child = CHILD.doc(REVIEW);
        ArmedId childId = new ArmedId(CHILD.id());
        IllegalStateException hashFailure = new IllegalStateException(HASH_FAILED);
        List<RuntimeException> caught = new ArrayList<>();
        GraphDefinition<Doc, DocStatus, DocTransition> graph = graphWhoseChildArmsItsIdentityBeforeFailing(
                child, childId, hashFailure, caught);
        try (LibraryLog log = LibraryLog.runtime(Level.FINER);
             MachineRegistry registry = MachineRegistry.builder().add(StateMachines.from(graph)
                .state(Doc::status, Doc::setStatus).identity((Doc doc) -> doc == child ? childId : doc.id())
                .clock(InstantSource.fixed(Instant.EPOCH)).recordTrail()).build()) {
            TransitionAbortedException thrown = assertThrows(TransitionAbortedException.class,
                    () -> registry.of(DOCS).execute(root, SUBMIT));
            List<String> lines = log.records().stream().map(LogRecord::getMessage).toList();
            assertTrue(lines.stream().noneMatch(LogMark.COLLECT_ROLLBACK::isIn), lines.toString());
            assertTrue(lines.stream().anyMatch((String line) -> line.startsWith(LogMark.CALL.text())
                    && line.endsWith(" depth=0 poison error=" + thrown)), lines.toString());
            assertEquals(StatesWritten.NONE, thrown.statesWritten());
            assertEquals(1, caught.size());
            assertSame(caught.get(0), thrown);
            assertSame(hashFailure, thrown.getCause());
            assertTrue(thrown.getMessage().contains("the cascade to Doc/DocStatus failed: " + hashFailure),
                    thrown.getMessage());
            TransitionAbortedException element = assertInstanceOf(TransitionAbortedException.class,
                    thrown.getSuppressed()[0]);
            assertTrue(element.getMessage().contains("the action Publish threw"), element.getMessage());
            assertEquals(Optional.of("written by the child"), thrown.flow().get(HIDDEN_NOTE));
            assertEquals(List.of(root, child), hopEntitiesOf(thrown.flow()));
        }
        assertEquals(List.of(DRAFT, REVIEW), List.of(root.status(), child.status()));
    }

    /**
     * SUBMIT cascades PUBLISH to {@code child} with COLLECT and notes what it catches; the child's PUBLISH writes a
     * note, arms {@code childId} to throw {@code hashFailure} when hashed, and fails.
     */
    private static GraphDefinition<Doc, DocStatus, DocTransition> graphWhoseChildArmsItsIdentityBeforeFailing(
            Doc child, ArmedId childId, IllegalStateException hashFailure, List<RuntimeException> caught) {
        return docStates()
                .transition(SUBMIT, DRAFT, REVIEW)
                    .action(SUBMIT_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                        try {
                            ctx.cascadeAll(DOCS, List.of(child), PUBLISH, CascadePolicy.COLLECT);
                        } catch (RuntimeException thrown) {
                            caught.add(thrown);
                        }
                        return ActionOutcome.ok();
                    })
                    .endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED)
                    .action(PUBLISH_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                        ctx.flow().put(HIDDEN_NOTE, "written by the child");
                        childId.onHash = () -> {
                            throw hashFailure;
                        };
                        throw new IllegalArgumentException("the child failed");
                    })
                    .endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()
                .build();
    }

    /** The entity of every hop in the trail of {@code flow}, in order. */
    private static List<Object> hopEntitiesOf(FlowView flow) {
        List<Object> hops = new ArrayList<>();
        for (FlowEntry entry : flow.trail()) {
            if (entry instanceof FlowEntry.Hop hop) {
                hops.add(hop.hop().entity());
            }
        }
        return hops;
    }

    @Test
    void anIdentityThatStopsANestedCollectRollbackStopsTheEnclosingCollectToo() {
        Doc root = ROOT.doc(DRAFT);
        Doc first = FIRST.doc(DRAFT);
        Doc second = SECOND.doc(DRAFT);
        Doc element = ELEMENT.doc(REVIEW);
        ArmedId elementId = new ArmedId(ELEMENT.id());
        IllegalStateException hashFailure = new IllegalStateException(HASH_FAILED);
        List<String> ran = new ArrayList<>();
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docStates()
                .transition(SUBMIT, DRAFT, REVIEW)
                    .action(SUBMIT_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                        ran.add("submit " + ctx.entity().id());
                        try {
                            if (ctx.entity() == root) {
                                ctx.cascadeAll(DOCS, List.of(first, second), SUBMIT, CascadePolicy.COLLECT);
                            } else if (ctx.entity() == first) {
                                ctx.cascadeAll(DOCS, List.of(element), PUBLISH, CascadePolicy.COLLECT);
                            }
                        } catch (RuntimeException thrown) {
                            // the call is poisoned anyway
                        }
                        return ActionOutcome.ok();
                    })
                    .endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED)
                    .action(PUBLISH_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                        ran.add("publish " + ctx.entity().id());
                        elementId.onHash = () -> {
                            elementId.onHash = () -> { };
                            throw hashFailure;
                        };
                        throw new IllegalArgumentException(ELEMENT_FAILED);
                    })
                    .endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()
                .build();
        try (MachineRegistry registry = MachineRegistry.builder().add(StateMachines.from(graph)
                .state(Doc::status, Doc::setStatus).identity((Doc doc) -> doc == element ? elementId : doc.id()))
                .build()) {
            TransitionAbortedException thrown = assertThrows(TransitionAbortedException.class,
                    () -> registry.of(DOCS).execute(root, SUBMIT));
            assertSame(hashFailure, thrown.getCause());
        }
        assertEquals(List.of("submit root", "submit first", "publish element"), ran);
        assertEquals(List.of(DRAFT, DRAFT, DRAFT, REVIEW),
                List.of(root.status(), first.status(), second.status(), element.status()));
    }
}
