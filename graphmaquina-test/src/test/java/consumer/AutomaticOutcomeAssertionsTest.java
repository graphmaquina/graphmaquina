package consumer;

import static consumer.GraphAssertionErrors.assertFailure;
import static io.github.graphmaquina.test.fixtures.CallbackNames.OPEN_GUARD;
import static io.github.graphmaquina.test.fixtures.TestDomain.entity;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.AutomaticStep;
import io.github.graphmaquina.api.Eligibility;
import io.github.graphmaquina.api.FlowView;
import io.github.graphmaquina.api.IgnoreReason;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.Reaction;
import io.github.graphmaquina.api.RejectionKind;
import io.github.graphmaquina.internal.EngineReason;
import io.github.graphmaquina.name.GuardName;
import io.github.graphmaquina.test.FailedOutcomeAssert;
import io.github.graphmaquina.test.GraphAssertionError;
import io.github.graphmaquina.test.IgnoredOutcomeAssert;
import io.github.graphmaquina.test.OutcomeAssert;
import io.github.graphmaquina.test.RejectionsAssert;
import io.github.graphmaquina.test.fixtures.EntityId;
import io.github.graphmaquina.test.fixtures.TestDomain;
import io.github.graphmaquina.test.fixtures.TestDomain.Entity;
import io.github.graphmaquina.test.fixtures.TestDomain.Id;
import io.github.graphmaquina.test.fixtures.TestDomain.State;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Contract of what the outcome view offers over the automatic steps of a call: the list, the three searches and their
 * "none" counterparts, and the rejections of a blocked attempt. A search fails with an absent actual value when it
 * finds nothing, a "none" check carries what it found, a result of another machine is a programming error in the
 * calling test, and every expectation gets its own null-subject case. The views of the list itself are in
 * {@link AutomaticStepsAssertionsTest}.
 */
class AutomaticOutcomeAssertionsTest {

    private static final GuardName PEER_GUARD = new GuardName("peerGuard");
    private static final GuardName SIBLING_GUARD = new GuardName("siblingGuard");

    // --- automaticSteps() ----------------------------------------------------------------------------

    @Test
    void theStepsOfAnOutcomeAreAViewNamedAfterIt() {
        Entity entity = entity(State.READY);
        OutcomeAssert<Entity, State, Id> view =
                OutcomeAssert.assertThat(withSteps(entity, done(entity, applied(entity))));
        view.automaticSteps().hasSize(1);
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.automaticSteps().hasSize(2)),
                Context.OUTCOME.then(Part.AUTOMATIC_STEPS), Property.SIZE, 2, 1);
        OutcomeAssert.assertThat(applied(entity)).automaticSteps().isEmpty();
    }

    @Test
    void nullSubjectFailsTheStepsOfAnOutcome() {
        Outcome<Entity, State, Id> none = null;
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> OutcomeAssert.assertThat(none).automaticSteps().hasSize(1)),
                Context.OUTCOME.then(Part.AUTOMATIC_STEPS), Property.SIZE, 1, null);
    }

    // --- automaticFailure() --------------------------------------------------------------------------

    @Test
    void anAutomaticFailureIsFoundAndReadWithTheViewOfAFailedOutcome() {
        Entity entity = entity(State.READY);
        OutcomeAssert<Entity, State, Id> view = OutcomeAssert.assertThat(withSteps(entity,
                done(entity, applied(entity)), done(entity, failed(entity))));
        view.automaticFailure().hasTarget(State.DONE).hasFailureTransition(Id.RECOVER).movedTo(State.FAILED);
    }

    @Test
    void anAutomaticFailureNestedInAnAttemptIsFound() {
        Entity entity = entity(State.READY);
        Outcome<Entity, State, Id> inner = withSteps(entity, done(entity, failed(entity)));
        OutcomeAssert.assertThat(withSteps(entity, done(entity, inner))).automaticFailure()
                .hasFailureTransition(Id.RECOVER);
    }

    @Test
    void noAutomaticFailureFailsTheSearchWithAnAbsentActualValue() {
        Entity entity = entity(State.READY);
        OutcomeAssert<Entity, State, Id> view =
                OutcomeAssert.assertThat(withSteps(entity, done(entity, applied(entity))));
        assertFailure(assertThrows(GraphAssertionError.class, view::automaticFailure),
                Context.OUTCOME, Property.AUTOMATIC_FAILURE, "a failed automatic attempt", null);
    }

    @Test
    void nullSubjectFailsTheSearchForAFailure() {
        Outcome<Entity, State, Id> none = null;
        assertFailure(assertThrows(GraphAssertionError.class, () -> OutcomeAssert.assertThat(none).automaticFailure()),
                Context.OUTCOME, Property.AUTOMATIC_FAILURE, "a failed automatic attempt", null);
    }

    @Test
    void aFailureOfAnotherMachineIsAProgrammingErrorNotAWrongAnswer() {
        Entity entity = entity(State.READY);
        Outcome<?, ?, ?> foreign =
                new Outcome.Failed<>(EntityId.FOREIGN.text(), Other.A, Other.GO, Other.B, Other.GO, Other.B,
                        Reason.BOOM.text(), Optional.empty(), List.of(), List.of());
        OutcomeAssert<Entity, State, Id> view =
                OutcomeAssert.assertThat(withSteps(entity, done(EntityId.FOREIGN.text(), foreign)));
        assertThrows(IllegalArgumentException.class, view::automaticFailure);
    }

    // --- hasNoAutomaticFailure() ---------------------------------------------------------------------

    @Test
    void hasNoAutomaticFailureHoldsWithoutOneAndCarriesTheOneItFinds() {
        Entity entity = entity(State.READY);
        OutcomeAssert<Entity, State, Id> clean = OutcomeAssert.assertThat(withSteps(entity,
                done(entity, applied(entity))));
        assertSame(clean, clean.hasNoAutomaticFailure());
        Outcome.Failed<Entity, State, Id> failure = failed(entity);
        OutcomeAssert<Entity, State, Id> broken = OutcomeAssert.assertThat(withSteps(entity, done(entity, failure)));
        assertFailure(assertThrows(GraphAssertionError.class, broken::hasNoAutomaticFailure),
                Context.OUTCOME, Property.AUTOMATIC_FAILURE, Reported.NONE, failure);
    }

    @Test
    void nullSubjectFailsHasNoAutomaticFailure() {
        Outcome<Entity, State, Id> none = null;
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> OutcomeAssert.assertThat(none).hasNoAutomaticFailure()), Context.OUTCOME,
                Property.AUTOMATIC_FAILURE, Reported.NONE, null);
    }

    // --- automaticAbort() ----------------------------------------------------------------------------

    @Test
    void anAutomaticAbortIsFoundAndReadByItsCause() {
        Entity entity = entity(State.READY);
        IllegalStateException cause = new IllegalStateException(Reason.DOWN.text());
        OutcomeAssert.assertThat(withSteps(entity, done(entity, applied(entity)),
                        new AutomaticStep.Aborted(TestDomain.KEY, entity, cause)))
                .automaticAbort().hasCause(IllegalStateException.class).hasCauseSameAs(cause);
    }

    @Test
    void noAutomaticAbortFailsTheSearchWithAnAbsentActualValue() {
        Entity entity = entity(State.READY);
        OutcomeAssert<Entity, State, Id> view = OutcomeAssert.assertThat(applied(entity));
        assertFailure(assertThrows(GraphAssertionError.class, view::automaticAbort),
                Context.OUTCOME, Property.AUTOMATIC_ABORT, "an aborted automatic step", null);
    }

    @Test
    void nullSubjectFailsTheSearchForAnAbort() {
        Outcome<Entity, State, Id> none = null;
        assertFailure(assertThrows(GraphAssertionError.class, () -> OutcomeAssert.assertThat(none).automaticAbort()),
                Context.OUTCOME, Property.AUTOMATIC_ABORT, "an aborted automatic step", null);
    }

    @Test
    void hasNoAutomaticAbortHoldsWithoutOneAndCarriesTheCauseOfTheOneItFinds() {
        Entity entity = entity(State.READY);
        OutcomeAssert<Entity, State, Id> clean = OutcomeAssert.assertThat(applied(entity));
        assertSame(clean, clean.hasNoAutomaticAbort());
        IllegalStateException cause = new IllegalStateException(Reason.DOWN.text());
        OutcomeAssert<Entity, State, Id> broken = OutcomeAssert.assertThat(withSteps(entity,
                new AutomaticStep.Aborted(TestDomain.KEY, entity, cause)));
        assertFailure(assertThrows(GraphAssertionError.class, broken::hasNoAutomaticAbort),
                Context.OUTCOME, Property.AUTOMATIC_ABORT, Reported.NONE, cause);
    }

    @Test
    void nullSubjectFailsHasNoAutomaticAbort() {
        Outcome<Entity, State, Id> none = null;
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> OutcomeAssert.assertThat(none).hasNoAutomaticAbort()), Context.OUTCOME, Property.AUTOMATIC_ABORT,
                Reported.NONE, null);
    }

    // --- automaticBlock() and rejections() -----------------------------------------------------------

    @Test
    void anAutomaticBlockIsFoundAndItsRejectionsAreRead() {
        Entity entity = entity(State.READY);
        IgnoredOutcomeAssert<Entity, State, Id> blocked = OutcomeAssert.assertThat(
                withSteps(entity, done(entity, blockedAttempt(entity)))).automaticBlock();
        blocked.hasReason(IgnoreReason.NO_CANDIDATE_ADMITTED);
        blocked.rejections().hasSize(1).single().isIneligible().isRejectedByGuardNamed(OPEN_GUARD)
                .hasReason(Reason.NOT_YET.text()).transition(Id.FINISH).from(State.READY);
    }

    @Test
    void noAutomaticBlockFailsTheSearchWithAnAbsentActualValue() {
        Entity entity = entity(State.READY);
        OutcomeAssert<Entity, State, Id> view = OutcomeAssert.assertThat(withSteps(entity,
                done(entity, new Outcome.Ignored<>(entity, State.READY, IgnoreReason.NO_AUTOMATIC_TRANSITION))));
        assertFailure(assertThrows(GraphAssertionError.class, view::automaticBlock),
                Context.OUTCOME, Property.AUTOMATIC_BLOCK, "a blocked automatic attempt", null);
    }

    @Test
    void nullSubjectFailsTheSearchForABlock() {
        Outcome<Entity, State, Id> none = null;
        assertFailure(assertThrows(GraphAssertionError.class, () -> OutcomeAssert.assertThat(none).automaticBlock()),
                Context.OUTCOME, Property.AUTOMATIC_BLOCK, "a blocked automatic attempt", null);
    }

    @Test
    void aBlockOfAnotherMachineIsAProgrammingErrorNotAWrongAnswer() {
        Entity entity = entity(State.READY);
        Outcome<?, ?, ?> foreign =
                new Outcome.Ignored<>(EntityId.FOREIGN.text(), Other.A, IgnoreReason.NO_CANDIDATE_ADMITTED,
                List.of(new Eligibility.Ineligible<>(EntityId.FOREIGN.text(), Other.A, Other.GO,
                        EngineReason.of(Reason.REFUSED.text()), Optional.empty(), RejectionKind.NO_TRANSITION,
                        Optional.empty())));
        OutcomeAssert<Entity, State, Id> view =
                OutcomeAssert.assertThat(withSteps(entity, done(EntityId.FOREIGN.text(), foreign)));
        assertThrows(IllegalArgumentException.class, view::automaticBlock);
    }

    @Test
    void hasNoAutomaticBlockHoldsWithoutOneAndCarriesTheOneItFinds() {
        Entity entity = entity(State.READY);
        OutcomeAssert<Entity, State, Id> clean = OutcomeAssert.assertThat(applied(entity));
        assertSame(clean, clean.hasNoAutomaticBlock());
        Outcome.Ignored<Entity, State, Id> blocked = blockedAttempt(entity);
        OutcomeAssert<Entity, State, Id> broken = OutcomeAssert.assertThat(withSteps(entity, done(entity, blocked)));
        assertFailure(assertThrows(GraphAssertionError.class, broken::hasNoAutomaticBlock),
                Context.OUTCOME, Property.AUTOMATIC_BLOCK, Reported.NONE, blocked);
    }

    @Test
    void nullSubjectFailsHasNoAutomaticBlock() {
        Outcome<Entity, State, Id> none = null;
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> OutcomeAssert.assertThat(none).hasNoAutomaticBlock()), Context.OUTCOME, Property.AUTOMATIC_BLOCK,
                Reported.NONE, null);
    }

    @Test
    void theRejectionsAreCountedIndexedAndEmptyForAnyOtherReason() {
        Entity entity = entity(State.READY);
        RejectionsAssert<Entity, State, Id> rejections = OutcomeAssert.assertThat(withSteps(entity,
                done(entity, blockedAttempt(entity)))).automaticBlock().rejections();
        Context context = Context.OUTCOME.then(Part.AUTOMATIC_BLOCK).then(Part.AS_IGNORED).then(Part.REJECTIONS);
        assertSame(rejections, rejections.hasSize(1));
        rejections.atIndex(0).isIneligible();
        assertFailure(assertThrows(GraphAssertionError.class, () -> rejections.hasSize(2)), context, Property.SIZE, 2,
                1);
        assertFailure(assertThrows(GraphAssertionError.class, () -> rejections.atIndex(1)),
                context, Property.indexPresent(1), Boolean.TRUE, Boolean.FALSE);
        assertEquals(ArgumentError.NEGATIVE_INDEX.message(),
                assertThrows(IllegalArgumentException.class, () -> rejections.atIndex(-1)).getMessage());
        Outcome<Entity, State, Id> ignored =
                new Outcome.Ignored<>(entity, State.READY, IgnoreReason.NO_AUTOMATIC_TRANSITION);
        RejectionsAssert<Entity, State, Id> none = OutcomeAssert.assertThat(ignored).isIgnored().rejections();
        none.hasSize(0);
        assertFailure(assertThrows(GraphAssertionError.class, none::single),
                Context.IGNORED_OUTCOME.then(Part.REJECTIONS), Property.SIZE, 1, 0);
    }

    // --- the keyed searches --------------------------------------------------------------------------

    /**
     * The commit's watch reaction ran the chain of a peer machine, whose failure the core search reaches first, and the
     * machine's own failed attempt comes after it.
     */
    private static Outcome<Entity, State, Id> peerFirst(Entity entity, AutomaticStep... own) {
        Outcome<String, PeerState, PeerId> peerRun =
                new Outcome.Applied<>(EntityId.PEER.text(), PeerState.A, PeerId.GO, PeerState.B,
                        List.of(), List.of(), List.of(), FlowView.empty(),
                        List.of(new AutomaticStep.Done(PEER, EntityId.PEER.text(),
                                new Outcome.Failed<>(EntityId.PEER.text(), PeerState.A, PeerId.GO, PeerState.B,
                                        PeerId.BACK, PeerState.B, Reason.BOOM.text(), Optional.empty(), List.of(),
                                        List.of()))));
        return new Outcome.Applied<>(entity, State.NEW, Id.PREPARE, State.READY, List.of(),
                List.of(new Reaction.Done(PEER, EntityId.PEER.text(), peerRun)), List.of(), FlowView.empty(),
                List.of(own));
    }

    private static String name(MachineKey<?, ?, ?> key) {
        return key.entity().getName() + "/" + key.states().getName() + "/" + key.transitions().getName();
    }

    @Test
    void aPeersFailureFoundFirstThroughAReactionDoesNotHideTheMachinesOwn() {
        Entity entity = entity(State.READY);
        OutcomeAssert<Entity, State, Id> view =
                OutcomeAssert.assertThat(peerFirst(entity, done(entity, failed(entity))));
        IllegalArgumentException keyless = assertThrows(IllegalArgumentException.class, view::automaticFailure);
        assertTrue(keyless.getMessage().contains(name(PEER)), keyless.getMessage());
        assertTrue(keyless.getMessage().contains("automaticFailure(MachineKey)"), keyless.getMessage());
        FailedOutcomeAssert<Entity, State, Id> own = view.automaticFailure(TestDomain.KEY);
        own.hasFailureTransition(Id.RECOVER).movedTo(State.FAILED);
        FailedOutcomeAssert<String, PeerState, PeerId> peer = view.automaticFailure(PEER);
        peer.hasFailureTransition(PeerId.BACK).movedTo(PeerState.B);
    }

    @Test
    void aPeersBlockFoundFirstThroughAReactionDoesNotHideTheMachinesOwn() {
        Entity entity = entity(State.READY);
        Outcome<String, PeerState, PeerId> peerBlocked = new Outcome.Ignored<>(EntityId.PEER.text(), PeerState.A,
                IgnoreReason.NO_CANDIDATE_ADMITTED,
                List.of(new Eligibility.Ineligible<>(EntityId.PEER.text(), PeerState.A, PeerId.GO,
                        EngineReason.of(Reason.REFUSED.text()), Optional.empty(), RejectionKind.GUARD,
                        Optional.of(PEER_GUARD))));
        Outcome<String, PeerState, PeerId> peerRun =
                new Outcome.Applied<>(EntityId.PEER.text(), PeerState.A, PeerId.GO, PeerState.B,
                        List.of(), List.of(), List.of(), FlowView.empty(),
                        List.of(new AutomaticStep.Done(PEER, EntityId.PEER.text(), peerBlocked)));
        Outcome<Entity, State, Id> outcome = new Outcome.Applied<>(entity, State.NEW, Id.PREPARE, State.READY,
                List.of(), List.of(new Reaction.Done(PEER, EntityId.PEER.text(), peerRun)), List.of(), FlowView.empty(),
                List.of(done(entity, blockedAttempt(entity))));
        OutcomeAssert<Entity, State, Id> view = OutcomeAssert.assertThat(outcome);
        IllegalArgumentException keyless = assertThrows(IllegalArgumentException.class, view::automaticBlock);
        assertTrue(keyless.getMessage().contains(name(PEER)), keyless.getMessage());
        assertTrue(keyless.getMessage().contains("automaticBlock(MachineKey)"), keyless.getMessage());
        view.automaticBlock(TestDomain.KEY).rejections().single().isRejectedByGuardNamed(OPEN_GUARD);
        view.automaticBlock(PEER).rejections().single().isRejectedByGuardNamed(PEER_GUARD)
                .transition(PeerId.GO);
    }

    @Test
    void aPeersAbortFoundFirstThroughAReactionDoesNotHideTheMachinesOwn() {
        Entity entity = entity(State.READY);
        IllegalStateException peerCause = new IllegalStateException("peer down");
        IllegalArgumentException ownCause = new IllegalArgumentException("own down");
        Outcome<String, PeerState, PeerId> peerRun =
                new Outcome.Applied<>(EntityId.PEER.text(), PeerState.A, PeerId.GO, PeerState.B,
                        List.of(), List.of(), List.of(), FlowView.empty(),
                        List.of(new AutomaticStep.Aborted(PEER, EntityId.PEER.text(), peerCause)));
        Outcome<Entity, State, Id> outcome = new Outcome.Applied<>(entity, State.NEW, Id.PREPARE, State.READY,
                List.of(), List.of(new Reaction.Done(PEER, EntityId.PEER.text(), peerRun)), List.of(), FlowView.empty(),
                List.of(new AutomaticStep.Aborted(TestDomain.KEY, entity, ownCause)));
        OutcomeAssert<Entity, State, Id> view = OutcomeAssert.assertThat(outcome);
        view.automaticAbort().hasCauseSameAs(peerCause);
        view.automaticAbort(TestDomain.KEY).hasCauseSameAs(ownCause);
        view.automaticAbort(PEER).hasCauseSameAs(peerCause);
    }

    @Test
    void twoMachinesOfOneEntityAndOneStateEnumAreToldApartByTheirKeys() {
        Entity entity = entity(State.READY);
        Outcome.Failed<Entity, State, Id2> other = new Outcome.Failed<>(entity, State.READY, Id2.FINISH, State.DONE,
                Id2.RECOVER, State.FAILED, Reason.BOOM.text(), Optional.empty(), List.of(), List.of());
        OutcomeAssert<Entity, State, Id> view = OutcomeAssert.assertThat(withSteps(entity,
                new AutomaticStep.Done(SIBLING, entity, other), done(entity, failed(entity))));
        assertThrows(IllegalArgumentException.class, view::automaticFailure);
        view.automaticFailure(TestDomain.KEY).hasFailureTransition(Id.RECOVER);
        view.automaticFailure(SIBLING).hasFailureTransition(Id2.RECOVER);
    }

    @Test
    void aFailureOfTheSameEntityClassOverAnotherStateEnumIsNotTheMachinesOwn() {
        Entity entity = entity(State.READY);
        Outcome<?, ?, ?> foreign = new Outcome.Failed<>(entity, PeerState.A, PeerId.GO, PeerState.B, PeerId.BACK,
                PeerState.B, Reason.BOOM.text(), Optional.empty(), List.of(), List.of());
        OutcomeAssert<Entity, State, Id> view = OutcomeAssert.assertThat(withSteps(entity,
                new AutomaticStep.Done(PEER, entity, foreign)));
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, view::automaticFailure);
        assertTrue(error.getMessage().contains("states"), error.getMessage());
    }

    /** Two machines can share both enums and differ in the class of their entity alone. */
    @Test
    void aFailureOfAnotherEntityClassOverTheSameEnumsIsNotTheMachinesOwn() {
        Entity entity = entity(State.READY);
        MachineKey<String, State, Id> namesake = MachineKey.of(String.class, State.class, Id.class);
        Outcome<String, State, Id> foreign =
                new Outcome.Failed<>(EntityId.PEER.text(), State.READY, Id.FINISH, State.DONE, Id.RECOVER,
                        State.FAILED, Reason.BOOM.text(), Optional.empty(), List.of(), List.of());
        OutcomeAssert<Entity, State, Id> view = OutcomeAssert.assertThat(withSteps(entity,
                new AutomaticStep.Done(namesake, EntityId.PEER.text(), foreign)));
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, view::automaticFailure);
        assertTrue(error.getMessage().contains("entity expected " + Entity.class + " but was p"), error.getMessage());
    }

    /** The identifiers of a blocked attempt are those of its rejections: it carries no other. */
    @Test
    void aBlockOverOtherIdentifiersOfTheSameEntityAndStatesIsNotTheMachinesOwn() {
        Entity entity = entity(State.READY);
        Outcome<Entity, State, Id2> foreign = new Outcome.Ignored<>(entity, State.READY,
                IgnoreReason.NO_CANDIDATE_ADMITTED, List.of(new Eligibility.Ineligible<>(entity, State.READY,
                        Id2.FINISH, EngineReason.of(Reason.REFUSED.text()), Optional.empty(), RejectionKind.GUARD,
                        Optional.of(SIBLING_GUARD))));
        OutcomeAssert<Entity, State, Id> view = OutcomeAssert.assertThat(withSteps(entity,
                new AutomaticStep.Done(SIBLING, entity, foreign)));
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, view::automaticBlock);
        assertTrue(error.getMessage().contains("transitions expected " + Id2.class), error.getMessage());
        view.automaticBlock(SIBLING).rejections().single().isRejectedByGuardNamed(SIBLING_GUARD);
    }

    @Test
    void aKeyedSearchFailsClearlyWhenThatMachineHasNoSuchStep() {
        Entity entity = entity(State.READY);
        OutcomeAssert<Entity, State, Id> view = OutcomeAssert.assertThat(withSteps(entity,
                done(entity, failed(entity)), done(entity, blockedAttempt(entity)),
                new AutomaticStep.Aborted(TestDomain.KEY, entity, new IllegalStateException(Reason.DOWN.text()))));
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.automaticFailure(PEER)),
                Context.OUTCOME, Property.AUTOMATIC_FAILURE, "a failed automatic attempt of " + name(PEER), null);
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.automaticBlock(PEER)),
                Context.OUTCOME, Property.AUTOMATIC_BLOCK, "a blocked automatic attempt of " + name(PEER), null);
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.automaticAbort(PEER)),
                Context.OUTCOME, Property.AUTOMATIC_ABORT, "an aborted automatic step of " + name(PEER), null);
    }

    @Test
    void nullSubjectAndNullKeyFailTheKeyedSearches() {
        Outcome<Entity, State, Id> none = null;
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> OutcomeAssert.assertThat(none).automaticFailure(PEER)),
                Context.OUTCOME, Property.AUTOMATIC_FAILURE, "a failed automatic attempt of " + name(PEER), null);
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> OutcomeAssert.assertThat(none).automaticBlock(PEER)),
                Context.OUTCOME, Property.AUTOMATIC_BLOCK, "a blocked automatic attempt of " + name(PEER), null);
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> OutcomeAssert.assertThat(none).automaticAbort(PEER)),
                Context.OUTCOME, Property.AUTOMATIC_ABORT, "an aborted automatic step of " + name(PEER), null);
        OutcomeAssert<Entity, State, Id> view = OutcomeAssert.assertThat(applied(entity(State.READY)));
        assertEquals(ArgumentError.NULL_KEY.message(),
                assertThrows(NullPointerException.class, () -> view.automaticFailure(null)).getMessage());
        assertEquals(ArgumentError.NULL_KEY.message(),
                assertThrows(NullPointerException.class, () -> view.automaticBlock(null)).getMessage());
        assertEquals(ArgumentError.NULL_KEY.message(),
                assertThrows(NullPointerException.class, () -> view.automaticAbort(null)).getMessage());
    }

    // --- fixtures ------------------------------------------------------------------------------------

    /** States and identifiers of a machine that is not the test domain's. */
    enum Other { A, B, GO }

    /** States of a peer machine over strings. */
    enum PeerState { A, B }

    /** Transition identifiers of that peer machine. */
    enum PeerId { GO, BACK }

    /** Transition identifiers of a second machine over the test domain's entity and states. */
    enum Id2 { FINISH, RECOVER }

    private static final MachineKey<String, PeerState, PeerId> PEER =
            MachineKey.of(String.class, PeerState.class, PeerId.class);

    private static final MachineKey<Entity, State, Id2> SIBLING = MachineKey.of(Entity.class, State.class, Id2.class);

    private static Outcome.Applied<Entity, State, Id> applied(Entity entity) {
        return new Outcome.Applied<>(entity, State.NEW, Id.PREPARE, State.READY, List.of(), List.of());
    }

    private static Outcome.Applied<Entity, State, Id> withSteps(Entity entity, AutomaticStep... steps) {
        return new Outcome.Applied<>(entity, State.NEW, Id.PREPARE, State.READY, List.of(), List.of(), List.of(),
                FlowView.empty(), List.of(steps));
    }

    private static Outcome.Failed<Entity, State, Id> failed(Entity entity) {
        return new Outcome.Failed<>(entity, State.READY, Id.FINISH, State.DONE, Id.RECOVER, State.FAILED,
                Reason.BOOM.text(), Optional.empty(), List.of(), List.of());
    }

    /** An attempt whose only candidate, FINISH, was refused by its guard {@code open}. */
    private static Outcome.Ignored<Entity, State, Id> blockedAttempt(Entity entity) {
        return new Outcome.Ignored<>(entity, State.READY, IgnoreReason.NO_CANDIDATE_ADMITTED,
                List.of(new Eligibility.Ineligible<>(entity, State.READY, Id.FINISH,
                        EngineReason.of(Reason.NOT_YET.text()), Optional.empty(), RejectionKind.GUARD,
                        Optional.of(OPEN_GUARD))));
    }

    private static AutomaticStep.Done done(Object entity, Outcome<?, ?, ?> outcome) {
        return new AutomaticStep.Done(TestDomain.KEY, entity, outcome);
    }
}
