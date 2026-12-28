package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.DocParts.SUBMIT_ACTION;
import static io.github.graphmaquina.fixtures.SharedReasons.REFUSAL;
import static io.github.graphmaquina.fixtures.SharedTexts.DRAFT_FOUND_PUBLISHED;
import static io.github.graphmaquina.runtime.GivenReasons.GUARD_FAILED;
import static io.github.graphmaquina.runtime.Role.FAILING;
import static io.github.graphmaquina.runtime.Role.GOOD;
import static io.github.graphmaquina.runtime.Role.ROOT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.CallPhase;
import io.github.graphmaquina.api.CascadePolicy;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.GuardContext;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.MachineObserver;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.OutcomeCode;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.api.StatesWritten;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.dsl.GraphBuilder;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.error.CascadeCycleException;
import io.github.graphmaquina.error.CascadeException;
import io.github.graphmaquina.error.CommitFailedException;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.fixtures.DisplayTexts;
import io.github.graphmaquina.fixtures.DocReasons;
import io.github.graphmaquina.fixtures.Sneaky;
import io.github.graphmaquina.name.GuardName;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The engine names the states and identifiers of the application's enums by {@code name()} in the aborts, the commit
 * failures and the rejection reasons it builds, never through a {@code toString()} the application may override: one
 * that throws cannot keep a failed cascade from poisoning the call, nor a failure of the root step from reaching the
 * observers as the call's failure, and one that answers a display text changes no message.
 */
class UnprintableConstantTest {

    /** The reasons that the tests of this class give. */
    @Getter
    @RequiredArgsConstructor
    private enum Reason implements RejectionReason {
        SEAL_IS_CLOSED("a seal is closed"),
        NOT_APPROVED("not approved");

        private final String text;
    }

    /** States of a paper, printed as a display text, and not printable at all while {@link #unprintable} holds one. */
    enum Stage {
        DRAFT, REVIEW, PUBLISHED, ARCHIVED;

        /** What the {@code toString()} of every constant throws while it is present. */
        static Optional<Throwable> unprintable = Optional.empty();

        @Override
        public String toString() {
            if (unprintable.isPresent()) {
                throw Sneaky.raise(unprintable.get());
            }
            return DisplayTexts.stage(this);
        }
    }

    /** Identifiers of a paper, printed as a display text. */
    enum Move {
        SUBMIT, PUBLISH, ARCHIVE;

        @Override
        public String toString() {
            return DisplayTexts.move(this);
        }
    }

    /** States of a paper's seal, a sub-machine of the same entity, printed as a display text. */
    enum Seal {
        OPEN, SEALED;

        @Override
        public String toString() {
            return "seal " + name().toLowerCase(Locale.ROOT);
        }
    }

    /** The identifier of the seal machine, printed as a display text. */
    enum SealMove {
        CLOSE;

        @Override
        public String toString() {
            return "seal move " + name().toLowerCase(Locale.ROOT);
        }
    }

    static final MachineKey<Paper, Stage, Move> PAPERS = MachineKey.of(Paper.class, Stage.class, Move.class);
    static final MachineKey<Paper, Seal, SealMove> SEALS = MachineKey.of(Paper.class, Seal.class, SealMove.class);

    /** The machine of a paper's seal, which the tests of an exit bind as a sub-machine. */
    static final GraphDefinition<Paper, Seal, SealMove> SEAL_GRAPH = StateGraph.define(SEALS).initial(Seal.OPEN)
            .terminal(Seal.SEALED).statePolicy(Seal.OPEN, Reason.SEAL_IS_CLOSED)
            .transition(SealMove.CLOSE, Seal.OPEN, Seal.SEALED).endTransition()
            .build();

    /** A paper, with its stage and its seal; it prints by id. */
    @Getter(AccessLevel.PACKAGE)
    static final class Paper {
        private final String id;
        private Stage stage;
        private Seal seal = Seal.OPEN;

        /** Identified by its number, which the id writes after {@code p}. */
        Paper(int number, Stage stage) {
            this("p" + number, stage);
        }

        Paper(String id, Stage stage) {
            this.id = id;
            this.stage = stage;
        }

        void setStage(Stage stage) { this.stage = stage; }

        void setSeal(Seal seal) { this.seal = seal; }

        @Override
        public String toString() { return "Paper#" + id; }
    }

    /** The states of a paper, each with its policy, and no edge yet. */
    private static GraphBuilder<Paper, Stage, Move> paperStates() {
        return StateGraph.define(PAPERS).initial(Stage.DRAFT).terminal(Stage.ARCHIVED)
                .statePolicy(Stage.DRAFT, DocReasons.DRAFT_SUBMITTED)
                .statePolicy(Stage.REVIEW, DocReasons.REVIEW_PUBLISHED)
                .statePolicy(Stage.PUBLISHED, DocReasons.PUBLICATION_ARCHIVED);
    }

    /** Papers: SUBMIT runs {@code submit}, and PUBLISH is refused for {@code refused}. */
    private static GraphDefinition<Paper, Stage, Move> papers(Consumer<TransitionContext<Paper, Stage, Move>> submit,
                                                             Optional<Paper> refused) {
        return paperStates()
                .transition(Move.SUBMIT, Stage.DRAFT, Stage.REVIEW)
                    .action(SUBMIT_ACTION, (TransitionContext<Paper, Stage, Move> ctx) -> {
                        submit.accept(ctx);
                        return ActionOutcome.ok();
                    })
                    .endTransition()
                .transition(Move.PUBLISH, Stage.REVIEW, Stage.PUBLISHED)
                    .guard(new GuardName("NotRefused"), (GuardContext<Paper, Stage, Move> ctx) ->
                            refused.isPresent() && ctx.entity() == refused.get()
                                    ? GuardResult.reject(REFUSAL) : GuardResult.pass())
                    .endTransition()
                .transition(Move.ARCHIVE, Stage.PUBLISHED, Stage.ARCHIVED).endTransition()
                .build();
    }

    /** A registry of papers whose state getter throws for {@code unreadable}. */
    private static MachineRegistry registry(GraphDefinition<Paper, Stage, Move> graph, Optional<Paper> unreadable,
                                            MachineObserver observer) {
        return MachineRegistry.builder().observer(observer).add(StateMachines.from(graph).state(
                (Paper paper) -> {
                    if (unreadable.isPresent() && paper == unreadable.get()) {
                        throw new IllegalArgumentException("the state of " + paper.id() + " cannot be read");
                    }
                    return paper.stage();
                }, Paper::setStage).identity(Paper::id)).build();
    }

    /** What the {@code toString()} of a stage throws. */
    private enum Thrown { RUNTIME, ERROR }

    /** How the peers fail: in a cascade that cannot read one, in a COLLECT that cannot, or in one that rejects it. */
    private enum Scenario { CASCADE, COLLECT, AGGREGATE }

    private static Throwable failure(Thrown kind) {
        String message = "a stage cannot be printed";
        return kind == Thrown.ERROR ? new AssertionError(message) : new IllegalStateException(message);
    }

    /** Every way in which the peers fail, with each thing that the {@code toString()} of a stage throws. */
    static Stream<Arguments> unprintableCascades() {
        return Stream.of(Scenario.values()).flatMap((Scenario cascade) ->
                Stream.of(Thrown.values()).map((Thrown kind) -> Arguments.of(cascade, kind)));
    }

    @ParameterizedTest
    @MethodSource("unprintableCascades")
    void aCascadeThatFailsWhileNoStageCanBePrintedStillPoisonsTheCall(Scenario cascade, Thrown kind) {
        Paper root = new Paper(ROOT.id(), Stage.DRAFT);
        Paper good = new Paper(GOOD.id(), Stage.REVIEW);
        Paper failing = new Paper(FAILING.id(), Stage.REVIEW);
        List<Throwable> caught = new ArrayList<>();
        Consumer<TransitionContext<Paper, Stage, Move>> submit = (TransitionContext<Paper, Stage, Move> ctx) -> {
            Stage.unprintable = Optional.of(failure(kind));
            try {
                switch (cascade) {
                    case CASCADE -> ctx.cascade(PAPERS, failing, Move.PUBLISH);
                    default -> ctx.cascadeAll(PAPERS, List.of(good, failing), Move.PUBLISH, CascadePolicy.COLLECT);
                }
            } catch (RuntimeException | Error thrown) {
                caught.add(thrown);
            } finally {
                Stage.unprintable = Optional.empty();
            }
        };
        boolean aggregate = cascade == Scenario.AGGREGATE;
        Optional<Paper> refused = aggregate ? Optional.of(failing) : Optional.empty();
        Optional<Paper> unreadable = aggregate ? Optional.empty() : Optional.of(failing);
        ObserverTest.Recorder recorder = new ObserverTest.Recorder();
        try (MachineRegistry registry = registry(papers(submit, refused), unreadable, recorder)) {
            TransitionAbortedException thrown = assertThrows(TransitionAbortedException.class,
                    () -> registry.of(PAPERS).execute(root, Move.SUBMIT));
            assertEquals(aggregate, thrown instanceof CascadeException);
            assertTrue(thrown.getMessage().startsWith("transition aborted in Paper/Stage DRAFT -SUBMIT-> REVIEW: "),
                    thrown.getMessage());
        }
        assertEquals(1, caught.size());
        assertInstanceOf(TransitionAbortedException.class, caught.get(0));
        assertEquals(List.of(Stage.DRAFT, Stage.REVIEW, Stage.REVIEW),
                List.of(root.stage(), good.stage(), failing.stage()));
    }

    @ParameterizedTest
    @EnumSource
    void aRootStepThatFailsWhileNoStageCanBePrintedEndsAsAFailureTheObserversHear(Thrown kind) {
        Paper root = new Paper(ROOT.id(), Stage.DRAFT);
        IllegalArgumentException guardFailure = new IllegalArgumentException(GUARD_FAILED);
        GraphDefinition<Paper, Stage, Move> graph = paperStates()
                .transition(Move.SUBMIT, Stage.DRAFT, Stage.REVIEW)
                    .guard(new GuardName("Broken"), (GuardContext<Paper, Stage, Move> ctx) -> {
                        Stage.unprintable = Optional.of(failure(kind));
                        throw guardFailure;
                    })
                    .endTransition()
                .transition(Move.PUBLISH, Stage.REVIEW, Stage.PUBLISHED).endTransition()
                .transition(Move.ARCHIVE, Stage.PUBLISHED, Stage.ARCHIVED).endTransition()
                .build();
        ObserverTest.Recorder recorder = new ObserverTest.Recorder();
        try (MachineRegistry registry = registry(graph, Optional.empty(), recorder)) {
            TransitionAbortedException thrown = assertThrows(TransitionAbortedException.class,
                    () -> registry.of(PAPERS).execute(root, Move.SUBMIT));
            assertSame(guardFailure, thrown.getCause());
        } finally {
            Stage.unprintable = Optional.empty();
        }
        AskedCall submit = AskedCall.execute(PAPERS, Move.SUBMIT);
        assertEquals(List.of(submit.started(),
                submit.failed(CallPhase.GUARD, StatesWritten.NONE, TransitionAbortedException.class)),
                recorder.events);
        assertEquals(Stage.DRAFT, root.stage());
    }

    @Test
    void anAbortNamesTheConstantsAndNotTheirDisplayText() {
        Paper root = new Paper(ROOT.id(), Stage.DRAFT);
        Paper failing = new Paper(FAILING.id(), Stage.REVIEW);
        ObserverTest.Recorder recorder = new ObserverTest.Recorder();
        try (MachineRegistry registry = registry(papers((TransitionContext<Paper, Stage, Move> ctx) ->
                ctx.cascade(PAPERS, failing, Move.PUBLISH), Optional.empty()), Optional.of(failing), recorder)) {
            TransitionAbortedException thrown = assertThrows(TransitionAbortedException.class,
                    () -> registry.of(PAPERS).execute(root, Move.SUBMIT));
            assertEquals("transition aborted in Paper/Stage DRAFT -SUBMIT-> REVIEW: the cascade to Paper/Stage failed:"
                    + " java.lang.IllegalArgumentException: the state of failing cannot be read"
                    + " [route Paper/Stage#root]",
                    thrown.getMessage());
        }
    }

    @Test
    void aCascadeCycleNamesBothIdentifiers() {
        Paper root = new Paper(ROOT.id(), Stage.DRAFT);
        ObserverTest.Recorder recorder = new ObserverTest.Recorder();
        try (MachineRegistry registry = registry(papers((TransitionContext<Paper, Stage, Move> ctx) ->
                ctx.cascade(PAPERS, root, Move.PUBLISH), Optional.empty()), Optional.empty(), recorder)) {
            CascadeCycleException thrown = assertThrows(CascadeCycleException.class,
                    () -> registry.of(PAPERS).execute(root, Move.SUBMIT));
            assertTrue(thrown.getMessage().contains("; in flight running SUBMIT and requested PUBLISH"),
                    thrown.getMessage());
        }
    }

    @Test
    void aCommitConflictNamesTheStateItExpected() {
        Paper root = new Paper(ROOT.id(), Stage.DRAFT);
        ObserverTest.Recorder recorder = new ObserverTest.Recorder();
        try (MachineRegistry registry = registry(papers((TransitionContext<Paper, Stage, Move> ctx) ->
                root.setStage(Stage.PUBLISHED), Optional.empty()), Optional.empty(), recorder)) {
            CommitFailedException thrown = assertThrows(CommitFailedException.class,
                    () -> registry.of(PAPERS).execute(root, Move.SUBMIT));
            assertTrue(thrown.getMessage().contains(DRAFT_FOUND_PUBLISHED), thrown.getMessage());
        }
    }

    @Test
    void aRejectionInsideAnExitNamesTheNodeOfTheExit() {
        GraphDefinition<Paper, Stage, Move> papers = paperStates()
                .transition(Move.SUBMIT, Stage.DRAFT, Stage.REVIEW).endTransition()
                .transition(Move.PUBLISH, Stage.REVIEW, Stage.PUBLISHED)
                    .guard(new GuardName("Approved"),
                            (GuardContext<Paper, Stage, Move> ctx) -> GuardResult.reject(Reason.NOT_APPROVED))
                    .endTransition()
                .transition(Move.ARCHIVE, Stage.PUBLISHED, Stage.ARCHIVED).endTransition()
                .submachine(Stage.REVIEW, SEAL_GRAPH)
                    .exit(Seal.SEALED, Move.PUBLISH)
                    .endSubmachine()
                .build();
        Paper paper = new Paper(1, Stage.REVIEW);
        try (MachineRegistry registry = MachineRegistry.builder()
                .add(StateMachines.from(papers).state(Paper::stage, Paper::setStage).identity(Paper::id))
                .add(StateMachines.from(SEAL_GRAPH).state(Paper::seal, Paper::setSeal).identity(Paper::id))
                .build()) {
            TransitionAbortedException thrown = assertThrows(TransitionAbortedException.class,
                    () -> registry.of(SEALS).execute(paper, SealMove.CLOSE));
            assertTrue(thrown.getMessage().contains(
                    "rejected inside the exit of REVIEW by guard Approved: not approved"), thrown.getMessage());
        }
        assertEquals(List.of(Stage.REVIEW, Seal.OPEN), List.of(paper.stage(), paper.seal()));
    }

    @Test
    void aReservedExitRejectionNamesItsIdentifierAndItsNode() {
        GraphDefinition<Paper, Stage, Move> papers = paperStates()
                .transition(Move.SUBMIT, Stage.DRAFT, Stage.REVIEW).endTransition()
                .transition(Move.PUBLISH, Stage.REVIEW, Stage.PUBLISHED).endTransition()
                .transition(Move.ARCHIVE, Stage.PUBLISHED, Stage.ARCHIVED).endTransition()
                .submachine(Stage.REVIEW, SEAL_GRAPH)
                    .exit(Seal.SEALED, Move.PUBLISH)
                    .endSubmachine()
                .build();
        Paper paper = new Paper(1, Stage.REVIEW);
        try (MachineRegistry registry = MachineRegistry.builder()
                .add(StateMachines.from(papers).state(Paper::stage, Paper::setStage).identity(Paper::id))
                .add(StateMachines.from(SEAL_GRAPH).state(Paper::seal, Paper::setSeal).identity(Paper::id))
                .build()) {
            Outcome<Paper, Stage, Move> outcome = registry.of(PAPERS).execute(paper, Move.PUBLISH);
            assertEquals(OutcomeCode.RESERVED_EXIT, outcome.code());
            assertEquals("PUBLISH leaves REVIEW only when its sub-machine ends",
                    ((Outcome.Rejected<Paper, Stage, Move>) outcome).reason().text());
        }
        assertEquals(Stage.REVIEW, paper.stage());
    }
}
