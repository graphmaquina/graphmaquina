package consumer;

import static consumer.GraphAssertionErrors.assertFailure;
import static io.github.graphmaquina.api.WatchCondition.allIn;
import static io.github.graphmaquina.test.fixtures.CallbackNames.AUDIT_HOOK;
import static io.github.graphmaquina.test.fixtures.TestDomain.entity;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.CallOrigin;
import io.github.graphmaquina.api.CallRequest;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.IgnoreReason;
import io.github.graphmaquina.api.MachineCall;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.Reaction;
import io.github.graphmaquina.api.RejectionKind;
import io.github.graphmaquina.api.TransitionAction;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.api.TransitionRecord;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.error.AfterCommitException;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.error.UninitializedStateException;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.runtime.MachineRegistry;
import io.github.graphmaquina.runtime.StateMachines;
import io.github.graphmaquina.test.AbortedReactionAssert;
import io.github.graphmaquina.test.GraphAssertionError;
import io.github.graphmaquina.test.OutcomeAssert;
import io.github.graphmaquina.test.ReactionAssert;
import io.github.graphmaquina.test.ReactionsAssert;
import io.github.graphmaquina.test.TypedReactionsAssert;
import io.github.graphmaquina.test.fixtures.EntityId;
import io.github.graphmaquina.test.fixtures.TestDomain;
import io.github.graphmaquina.test.fixtures.TestDomain.Entity;
import io.github.graphmaquina.test.fixtures.TestDomain.Id;
import io.github.graphmaquina.test.fixtures.TestDomain.State;
import io.github.graphmaquina.test.internal.CheckedTypes;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import org.junit.jupiter.api.Test;

/**
 * Contract of the reaction views. An exception thrown by a reaction never propagates to the commit that
 * triggered it, so the two questions a test asks — "did this commit's own re-evaluations abort?" and "did
 * anything abort anywhere below it?" — are kept apart and each is pinned here. Selection is by entity identity
 * rather than equality, an outcome published untyped is never cast without checking it against the key, every
 * mismatch is read off the fields of the {@link GraphAssertionError} rather than off its type alone, except in
 * the few cases that only need a check to fail, and every public expectation whose subject can be null gets its
 * own null-subject case.
 */
class ReactionAssertionsTest {

    private static final String FORBIDDEN = "forbidden";
    private static final String DEEP = "deep";

    private static final ActionName SEND_SHIPMENT = new ActionName("SendShipment");

    // --- the premise of this task: the direct and the recursive check have different scopes ---------

    @Test
    void directAndRecursiveChecksHaveDifferentScopes() {
        Entity entity = entity(State.READY);
        Reaction.Aborted aborted =
                new Reaction.Aborted(TestDomain.KEY, entity, new IllegalStateException(Reason.DOWN.text()));
        Outcome.Applied<Entity, State, Id> nested = new Outcome.Applied<>(entity, State.NEW, Id.PREPARE, State.READY,
                List.of(), List.of(aborted));
        List<Reaction> reactions = List.of(new Reaction.Done(TestDomain.KEY, entity, nested));
        ReactionsAssert.assertThat(reactions).hasNoAborted();
        assertThrows(GraphAssertionError.class,
                () -> ReactionsAssert.assertThat(reactions).hasNoAbortedRecursively());
        ReactionsAssert.assertThat(reactions).forEntity(TestDomain.KEY, entity).single().isDone()
                .outcome().isApplied().movedTo(State.READY);
    }

    // --- the untyped list --------------------------------------------------------------------------

    @Test
    void sizeIsReadOffTheWholeList() {
        Entity entity = entity(State.READY);
        ReactionsAssert view = ReactionsAssert.assertThat(List.of(done(entity, applied(entity)),
                new Reaction.Aborted(TestDomain.KEY, entity, new IllegalStateException(Reason.DOWN.text()))));
        assertSame(view, view.hasSize(2));
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.hasSize(1)),
                Context.REACTIONS, Property.SIZE, 1, 2);
    }

    @Test
    void anEmptyListSatisfiesOnlyIsEmpty() {
        Entity entity = entity(State.READY);
        ReactionsAssert empty = ReactionsAssert.assertThat(List.of());
        assertSame(empty, empty.isEmpty());
        empty.hasNoAborted().hasNoAbortedRecursively();
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> ReactionsAssert.assertThat(List.of(done(entity, applied(entity)))).isEmpty()),
                Context.REACTIONS, Property.SIZE, 0, 1);
    }

    @Test
    void theViewCopiesTheListItWasGiven() {
        Entity entity = entity(State.READY);
        List<Reaction> mutable = new ArrayList<>();
        mutable.add(done(entity, applied(entity)));
        ReactionsAssert view = ReactionsAssert.assertThat(mutable);
        mutable.add(new Reaction.Aborted(TestDomain.KEY, entity, new IllegalStateException(Reason.DOWN.text())));
        mutable.clear();
        view.hasSize(1);
        view.hasNoAborted();
        view.forEntity(TestDomain.KEY, entity).hasSize(1);
    }

    // --- aborted: the direct check ------------------------------------------------------------------

    @Test
    void hasNoAbortedNamesThePositionAndCarriesTheCause() {
        Entity entity = entity(State.READY);
        IllegalStateException cause = new IllegalStateException(Reason.DOWN.text());
        ReactionsAssert view = ReactionsAssert.assertThat(List.of(done(entity, applied(entity)),
                new Reaction.Aborted(TestDomain.KEY, entity, cause)));
        GraphAssertionError error = assertThrows(GraphAssertionError.class, view::hasNoAborted);
        assertEquals(Context.REACTIONS.at(1).text(), error.context().value());
        assertEquals(Property.ABORTED_REACTION.text(), error.property().label());
        assertEquals(Reported.NONE, error.expected());
        assertSame(cause, error.actual());
    }

    @Test
    void hasNoAbortedChainsTheCauseOfTheAbortItNames() {
        Entity entity = entity(State.READY);
        IllegalStateException cause = new IllegalStateException(Reason.DOWN.text());
        ReactionsAssert view =
                ReactionsAssert.assertThat(List.of(new Reaction.Aborted(TestDomain.KEY, entity, cause)));
        GraphAssertionError error = assertThrows(GraphAssertionError.class, view::hasNoAborted);
        assertSame(cause, error.getCause());
    }

    @Test
    void hasNoAbortedIgnoresAnAbortThatOnlyTheRecursiveCheckSees() {
        Entity entity = entity(State.READY);
        Reaction.Aborted deep =
                new Reaction.Aborted(TestDomain.KEY, entity, new IllegalStateException(DEEP));
        Outcome.Failed<Entity, State, Id> failed = new Outcome.Failed<>(entity, State.NEW, Id.PREPARE,
                State.READY, Id.RECOVER,
                State.FAILED, Reason.BOOM.text(), Optional.empty(), List.of(), List.of(deep));
        ReactionsAssert view = ReactionsAssert.assertThat(List.of(done(entity, failed)));
        assertSame(view, view.hasNoAborted());
        assertFailure(assertThrows(GraphAssertionError.class, view::hasNoAbortedRecursively),
                Context.REACTIONS.at(0).outcomeReactions().at(0), Property.ABORTED_REACTION, Reported.NONE,
                deep.cause());
    }

    // --- aborted: the recursive check ---------------------------------------------------------------

    @Test
    void hasNoAbortedRecursivelyNamesTheWholePathToTheAbort() {
        Entity entity = entity(State.READY);
        Reaction.Aborted deepest =
                new Reaction.Aborted(TestDomain.KEY, entity, new IllegalStateException("deepest"));
        Outcome.Applied<Entity, State, Id> grandchild = new Outcome.Applied<>(entity, State.NEW,
                Id.PREPARE, State.READY, List.of(), List.of(deepest));
        Outcome.Applied<Entity, State, Id> child = new Outcome.Applied<>(entity, State.NEW, Id.PREPARE, State.READY,
                List.of(), List.of(done(entity, grandchild)));
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> ReactionsAssert.assertThat(List.of(done(entity, child))).hasNoAbortedRecursively()),
                Context.REACTIONS.at(0).outcomeReactions().at(0).outcomeReactions().at(0),
                Property.ABORTED_REACTION, Reported.NONE, deepest.cause());
    }

    @Test
    void hasNoAbortedRecursivelyReportsTheAbortNearestTheRoot() {
        Entity entity = entity(State.READY);
        Reaction.Aborted deep =
                new Reaction.Aborted(TestDomain.KEY, entity, new IllegalStateException(DEEP));
        Outcome.Applied<Entity, State, Id> child = new Outcome.Applied<>(entity, State.NEW, Id.PREPARE, State.READY,
                List.of(), List.of(deep));
        Reaction.Aborted shallow =
                new Reaction.Aborted(TestDomain.KEY, entity, new IllegalStateException("shallow"));
        assertFailure(assertThrows(GraphAssertionError.class, () -> ReactionsAssert
                        .assertThat(List.of(done(entity, child), shallow)).hasNoAbortedRecursively()),
                Context.REACTIONS.at(1), Property.ABORTED_REACTION, Reported.NONE, shallow.cause());
    }

    @Test
    void hasNoAbortedRecursivelyKeepsTheOrderOfTheReactionsThemselves() {
        Entity entity = entity(State.READY);
        Reaction.Aborted underTheFirst =
                new Reaction.Aborted(TestDomain.KEY, entity, new IllegalStateException("first"));
        Reaction.Aborted underTheSecond =
                new Reaction.Aborted(TestDomain.KEY, entity, new IllegalStateException("second"));
        Outcome.Applied<Entity, State, Id> left = new Outcome.Applied<>(entity, State.NEW, Id.PREPARE, State.READY,
                List.of(), List.of(underTheFirst));
        Outcome.Applied<Entity, State, Id> right = new Outcome.Applied<>(entity, State.NEW, Id.PREPARE, State.READY,
                List.of(), List.of(underTheSecond));
        assertFailure(assertThrows(GraphAssertionError.class, () -> ReactionsAssert
                        .assertThat(List.of(done(entity, left), done(entity, right)))
                        .hasNoAbortedRecursively()),
                Context.REACTIONS.at(0).outcomeReactions().at(0), Property.ABORTED_REACTION, Reported.NONE,
                underTheFirst.cause());
    }

    @Test
    void anIgnoredOrRejectedReactionOutcomeCarriesNoDescendants() {
        Entity entity = entity(State.READY);
        ReactionsAssert view = ReactionsAssert.assertThat(List.of(
                done(entity, new Outcome.Ignored<>(entity, State.READY, IgnoreReason.NO_WATCH)),
                done(entity, new Outcome.Rejected<>(entity, State.READY, Id.FINISH, FORBIDDEN,
                        RejectionKind.NO_TRANSITION, Optional.empty()))));
        assertSame(view, view.hasNoAborted());
        assertSame(view, view.hasNoAbortedRecursively());
    }

    @Test
    void anOutcomeSharedByTwoReactionsIsReportedAtItsFirstOccurrence() {
        Entity entity = entity(State.READY);
        Reaction.Aborted deep =
                new Reaction.Aborted(TestDomain.KEY, entity, new IllegalStateException(DEEP));
        Outcome.Applied<Entity, State, Id> shared = new Outcome.Applied<>(entity, State.NEW, Id.PREPARE, State.READY,
                List.of(), List.of(deep));
        assertFailure(assertThrows(GraphAssertionError.class, () -> ReactionsAssert
                        .assertThat(List.of(done(entity, shared), done(entity, shared)))
                        .hasNoAbortedRecursively()),
                Context.REACTIONS.at(0).outcomeReactions().at(0), Property.ABORTED_REACTION, Reported.NONE,
                deep.cause());
    }

    /**
     * The identity set is a bound on work, and work is the only thing that can observe it: two outcomes
     * that are {@code equals} are records whose reaction lists are equal element by element, so their
     * subtrees are isomorphic and no path, cause or verdict can tell "descended twice" from "descended
     * once". A shared-outcome chain is where the difference becomes measurable. Thirty levels, each one a
     * pair of reactions over the SAME child outcome, is 31 outcomes to visit with the identity set and
     * 2^31 - 1 reactions to visit without it; and a {@code HashSet} in its place is no better, because
     * hashing one of these outcomes walks the same doubling tree. Either mutation turns this assertion into
     * a hang, so the deadline is what kills them.
     */
    @Test
    void aSharedOutcomeIsDescendedIntoOnceSoADeepSharedGraphStaysLinear() {
        Entity entity = entity(State.READY);
        List<Reaction> reactions = List.of(done(entity, sharedChain(entity, 30)));
        assertTimeoutPreemptively(Duration.ofSeconds(5),
                () -> ReactionsAssert.assertThat(reactions).hasNoAbortedRecursively());
    }

    // --- selection ----------------------------------------------------------------------------------

    @Test
    void selectionIsByEntityIdentityAndByKey() {
        Entity entity = new Entity(EntityId.SAME.text(), State.READY);
        Entity twin = new Entity(EntityId.SAME.text(), State.READY);
        Other other = new Other(EntityId.STRANGER.text());
        List<Reaction> reactions = List.of(done(entity, applied(entity)),
                new Reaction.Done(OTHERS, other, new Outcome.Ignored<>(other, Flag.OFF, IgnoreReason.NO_WATCH)));
        ReactionsAssert view = ReactionsAssert.assertThat(reactions);
        view.hasSize(2);
        view.forEntity(TestDomain.KEY, entity).single().isDone().outcome().isApplied().movedTo(State.READY);
        view.forEntity(OTHERS, other).single().isDone().outcome().isIgnored().from(Flag.OFF);
        view.forEntity(TestDomain.KEY, twin).hasSize(0);
    }

    @Test
    void selectionIsByReferenceNotByEquality() {
        Other other = new Other(EntityId.STRANGER.text());
        Other twin = new Other(EntityId.STRANGER.text());
        assertEquals(other, twin);
        assertNotSame(other, twin);
        ReactionsAssert view = ReactionsAssert.assertThat(List.of(
                new Reaction.Done(OTHERS, other, new Outcome.Ignored<>(other, Flag.OFF, IgnoreReason.NO_WATCH))));
        view.forEntity(OTHERS, other).single().isDone().outcome().isIgnored().from(Flag.OFF);
        view.forEntity(OTHERS, twin).hasSize(0);
    }

    @Test
    void selectionSeparatesTwoMachinesOverTheSameEntityInstance() {
        Entity entity = entity(State.READY);
        List<Reaction> both = List.of(done(entity, applied(entity)),
                new Reaction.Done(SHELVES, entity, new Outcome.Ignored<>(entity, Shelf.OUT, IgnoreReason.NO_WATCH)));
        ReactionsAssert view = ReactionsAssert.assertThat(both);
        view.hasSize(2);
        view.forEntity(TestDomain.KEY, entity).single().isDone().outcome()
                .isApplied().movedTo(State.READY);
        view.forEntity(SHELVES, entity).single().isDone().outcome().isIgnored().from(Shelf.OUT);
    }

    @Test
    void anEntityWithNoReactionsSelectsAnEmptyViewRatherThanFailing() {
        Entity entity = entity(State.READY);
        Entity absent = new Entity(EntityId.ABSENT.text(), State.READY);
        TypedReactionsAssert<Entity, State, Id> selected = ReactionsAssert
                .assertThat(List.of(done(entity, applied(entity)))).forEntity(TestDomain.KEY, absent);
        assertSame(selected, selected.hasSize(0));
        assertFailure(assertThrows(GraphAssertionError.class, selected::single),
                Context.REACTIONS.forKey(TestDomain.KEY), Property.SIZE, 1, 0);
    }

    @Test
    void selectionKeepsDuplicatesAndTheirOrder() {
        Entity entity = entity(State.READY);
        Reaction.Aborted aborted =
                new Reaction.Aborted(TestDomain.KEY, entity, new IllegalStateException(Reason.DOWN.text()));
        TypedReactionsAssert<Entity, State, Id> selected = ReactionsAssert
                .assertThat(List.of(done(entity, applied(entity)), aborted,
                        done(entity, new Outcome.Ignored<>(entity, State.READY, IgnoreReason.NO_WATCH))))
                .forEntity(TestDomain.KEY, entity);
        selected.hasSize(3);
        selected.atIndex(0).isDone().outcome().isApplied().movedTo(State.READY);
        selected.atIndex(1).isAborted().hasCauseSameAs(aborted.cause());
        selected.atIndex(2).isDone().outcome().isIgnored().hasReason(IgnoreReason.NO_WATCH);
        assertFailure(assertThrows(GraphAssertionError.class, selected::single),
                Context.REACTIONS.forKey(TestDomain.KEY), Property.SIZE, 1, 3);
    }

    @Test
    void anIndexBeyondTheSelectionFailsAsAnAssertion() {
        Entity entity = entity(State.READY);
        TypedReactionsAssert<Entity, State, Id> selected = ReactionsAssert
                .assertThat(List.of(done(entity, applied(entity)))).forEntity(TestDomain.KEY, entity);
        assertFailure(assertThrows(GraphAssertionError.class, () -> selected.atIndex(1)),
                Context.REACTIONS.forKey(TestDomain.KEY), Property.indexPresent(1), true, false);
        assertFailure(assertThrows(GraphAssertionError.class, () -> selected.hasSize(2)),
                Context.REACTIONS.forKey(TestDomain.KEY), Property.SIZE, 2, 1);
    }

    @Test
    void aNegativeIndexIsAnArgumentError() {
        Entity entity = entity(State.READY);
        TypedReactionsAssert<Entity, State, Id> selected = ReactionsAssert
                .assertThat(List.of(done(entity, applied(entity)))).forEntity(TestDomain.KEY, entity);
        assertEquals(ArgumentError.NEGATIVE_INDEX.message(),
                assertThrows(IllegalArgumentException.class, () -> selected.atIndex(-1)).getMessage());
    }

    // --- one reaction ---------------------------------------------------------------------------------

    @Test
    void aReactionIsEitherDoneOrAborted() {
        Entity entity = entity(State.READY);
        Context where = Context.REACTIONS.forKey(TestDomain.KEY).at(0);
        ReactionAssert<Entity, State, Id> ok = single(done(entity, applied(entity)), entity);
        assertFailure(assertThrows(GraphAssertionError.class, ok::isAborted),
                where, Property.KIND, Variant.ABORTED.text(), Variant.DONE.text());
        ReactionAssert<Entity, State, Id> broken = single(
                new Reaction.Aborted(TestDomain.KEY, entity, new IllegalStateException(Reason.DOWN.text())), entity);
        assertFailure(assertThrows(GraphAssertionError.class, broken::isDone),
                where, Property.KIND, Variant.DONE.text(), Variant.ABORTED.text());
    }

    @Test
    void aDoneReactionExposesEveryOutcomeVariant() {
        Entity entity = entity(State.READY);
        single(done(entity, applied(entity)), entity).isDone().outcome().isApplied()
                .movedTo(State.READY).from(State.NEW).hasEntitySameAs(entity);
        single(done(entity, new Outcome.Ignored<>(entity, State.READY, IgnoreReason.NO_WATCH)), entity)
                .isDone().outcome().isIgnored().hasNoRequestedTransition().hasRecordedState(State.READY);
        single(done(entity, new Outcome.Rejected<>(entity, State.READY, Id.FINISH, FORBIDDEN,
                RejectionKind.NO_TRANSITION, Optional.empty())), entity)
                .isDone().outcome().isRejected().hasNoTransition().hasReason(FORBIDDEN);
        single(done(entity, new Outcome.Failed<>(entity, State.NEW, Id.PREPARE, State.READY, Id.RECOVER,
                State.FAILED, Reason.BOOM.text(), Optional.empty(), List.of(), List.of())), entity)
                .isDone().outcome().isFailed().movedTo(State.FAILED).hasTarget(State.READY);
    }

    @Test
    void anAbortedReactionComparesItsCauseByTypeAndByReference() {
        Entity entity = entity(State.READY);
        IllegalStateException cause = new IllegalStateException(Reason.DOWN.text());
        IllegalStateException twin = new IllegalStateException(Reason.DOWN.text());
        AbortedReactionAssert<Entity, State, Id> view =
                single(new Reaction.Aborted(TestDomain.KEY, entity, cause), entity).isAborted();
        Context where = Context.REACTIONS.forKey(TestDomain.KEY).at(0);
        assertSame(view, view.hasCause(IllegalStateException.class));
        assertSame(view, view.hasCause(RuntimeException.class));
        assertSame(view, view.hasCauseSameAs(cause));
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> view.hasCause(IllegalArgumentException.class)),
                where, Property.CAUSE, IllegalArgumentException.class, cause);
        GraphAssertionError error =
                assertThrows(GraphAssertionError.class, () -> view.hasCauseSameAs(twin));
        assertEquals(where.text(), error.context().value());
        assertEquals(Property.CAUSE.text(), error.property().label());
        assertSame(twin, error.expected());
        assertSame(cause, error.actual());
    }

    /**
     * {@link IllegalStateException} inherits {@link Object}'s identity equality, so the case above cannot
     * tell a reference comparison from an equality one. A cause that declares every instance of its type
     * equal can: {@code hasCauseSameAs} must still reject the twin.
     */
    @Test
    void hasCauseSameAsRejectsATwinThatCallsItselfEqual() {
        Entity entity = entity(State.READY);
        EqualCause cause = new EqualCause();
        EqualCause twin = new EqualCause();
        assertEquals(cause, twin);
        assertNotSame(cause, twin);
        AbortedReactionAssert<Entity, State, Id> view =
                single(new Reaction.Aborted(TestDomain.KEY, entity, cause), entity).isAborted();
        assertSame(view, view.hasCauseSameAs(cause));
        GraphAssertionError error =
                assertThrows(GraphAssertionError.class, () -> view.hasCauseSameAs(twin));
        assertEquals(Context.REACTIONS.forKey(TestDomain.KEY).at(0).text(), error.context().value());
        assertEquals(Property.CAUSE.text(), error.property().label());
        assertSame(twin, error.expected());
        assertSame(cause, error.actual());
    }

    @Test
    void anAfterCommitFailureIsReportedAsTheCauseItIs() {
        Entity entity = entity(State.READY);
        TransitionRecord<Entity, State, Id> hop = new TransitionRecord<>(TestDomain.KEY, entity, State.NEW, Id.PREPARE,
                State.READY, TransitionKind.MOVE, Optional.empty(), 0);
        AfterCommitException cause = new AfterCommitException(
                new MachineCall(TestDomain.KEY, entity, CallRequest.EXECUTE, Optional.of(Id.PREPARE),
                        CallOrigin.APPLICATION), List.of(), List.of(hop), hop,
                AUDIT_HOOK, new IllegalStateException("the hook threw"));
        AbortedReactionAssert<Entity, State, Id> view =
                single(new Reaction.Aborted(TestDomain.KEY, entity, cause), entity).isAborted();
        view.hasCause(AfterCommitException.class).hasCauseSameAs(cause);
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> view.hasCause(TransitionAbortedException.class)),
                Context.REACTIONS.forKey(TestDomain.KEY).at(0), Property.CAUSE,
                TransitionAbortedException.class, cause);
    }

    // --- a narrowed view keeps where it came from -------------------------------------------------------

    @Test
    void aNestedOutcomeNamesThePathToTheReactionItCameFrom() {
        Entity entity = entity(State.READY);
        ReactionAssert<Entity, State, Id> reaction = single(done(entity, applied(entity)), entity);
        Context where = Context.REACTIONS.forKey(TestDomain.KEY).at(0).then(Part.OUTCOME);
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> reaction.isDone().outcome().from(State.READY)), where, Property.FROM, State.READY, State.NEW);
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> reaction.isDone().outcome().isApplied().movedTo(State.NEW)),
                where.then(Part.AS_APPLIED), Property.MOVED_TO, State.NEW, State.READY);
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> reaction.isDone().outcome().isApplied().reactions().hasSize(1)),
                where.then(Part.AS_APPLIED).then(Part.REACTIONS), Property.SIZE, 1, 0);
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> reaction.isDone().outcome().isApplied().records().hasSize(1)),
                where.then(Part.AS_APPLIED).then(Part.RECORDS), Property.SIZE, 1, 0);
    }

    /**
     * One abort, reached by the direct check of a narrowed nested list and by the recursive check of the root, is
     * named by the path each of them took to reach it. Reading the nested list of reaction 1 as if it were the
     * root would name the abort {@code reactions[0]}, which in the root list is a reaction that did not abort.
     */
    @Test
    void anAbortBelowANarrowedOutcomeIsNamedByThePathOfTheViewThatFoundIt() {
        Entity entity = entity(State.READY);
        IllegalStateException cause = new IllegalStateException("nested boom");
        Outcome.Applied<Entity, State, Id> aborting = new Outcome.Applied<>(entity, State.NEW, Id.PREPARE,
                State.READY, List.of(), List.of(new Reaction.Aborted(TestDomain.KEY, entity, cause)));
        List<Reaction> root = List.of(
                done(entity, new Outcome.Ignored<>(entity, State.READY, IgnoreReason.NO_RULE_MATCHED)),
                done(entity, aborting));
        Context nested = Context.REACTIONS.forKey(TestDomain.KEY).at(1).then(Part.OUTCOME).then(Part.AS_APPLIED)
                .then(Part.REACTIONS);
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> ReactionsAssert.assertThat(root).forEntity(TestDomain.KEY, entity).atIndex(1)
                                .isDone().outcome().isApplied().reactions().hasNoAborted()),
                nested.at(0), Property.ABORTED_REACTION, Reported.NONE, cause);
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> ReactionsAssert.assertThat(root).hasNoAbortedRecursively()),
                Context.REACTIONS.at(1).outcomeReactions().at(0), Property.ABORTED_REACTION, Reported.NONE, cause);
    }

    @Test
    void theRecursiveCheckOfANestedListStartsFromThePathOfThatList() {
        Entity entity = entity(State.READY);
        IllegalStateException cause = new IllegalStateException("deepest");
        Outcome.Applied<Entity, State, Id> grandchild = new Outcome.Applied<>(entity, State.NEW, Id.PREPARE,
                State.READY, List.of(), List.of(new Reaction.Aborted(TestDomain.KEY, entity, cause)));
        Outcome.Applied<Entity, State, Id> child = new Outcome.Applied<>(entity, State.NEW, Id.PREPARE,
                State.READY, List.of(), List.of(done(entity, grandchild)));
        ReactionsAssert nested = ReactionsAssert.assertThat(List.of(done(entity, child)))
                .forEntity(TestDomain.KEY, entity).single().isDone().outcome().isApplied().reactions();
        assertFailure(assertThrows(GraphAssertionError.class, nested::hasNoAbortedRecursively),
                Context.REACTIONS.forKey(TestDomain.KEY)
                        .at(0).then(Part.OUTCOME).then(Part.AS_APPLIED).then(Part.REACTIONS)
                        .at(0).outcomeReactions().at(0),
                Property.ABORTED_REACTION, Reported.NONE, cause);
    }

    // --- the localized cast ---------------------------------------------------------------------------

    @Test
    void anOutcomeWhoseEntityDoesNotMatchTheKeyIsNeverCast() {
        Other other = new Other(EntityId.STRANGER.text());
        Outcome<Other, Flag, Switch> corrupt =
                new Outcome.Applied<>(other, Flag.OFF, Switch.FLIP, Flag.ON, List.of(), List.of());
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> CheckedTypes.outcome(TestDomain.KEY, corrupt));
        assertEquals(notOfTheMachine(Property.ENTITY, Entity.class, other), error.getMessage());
    }

    @Test
    void anOutcomeWhoseStatesDoNotMatchTheKeyIsNeverCast() {
        Entity entity = entity(State.READY);
        Outcome<Entity, Flag, Switch> corrupt =
                new Outcome.Applied<>(entity, Flag.OFF, Switch.FLIP, Flag.ON, List.of(), List.of());
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> CheckedTypes.outcome(TestDomain.KEY, corrupt));
        assertEquals(notOfTheMachine(Property.STATES, State.class, List.of(Flag.OFF, Flag.ON, Flag.ON)),
                error.getMessage());
    }

    /**
     * A failed outcome names three states that can diverge — its origin, the destination it was heading for
     * and the route it committed — and every outcome but an ignored one names the identifier it was asked
     * for. Only a raw construction can carry a foreign enum in one of them: here one in the route of a failed
     * outcome and one in the identifier of a rejected one, each checked on its own.
     */
    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void aForeignEnumIsNeverCastWhicheverFieldCarriesIt() {
        Entity entity = entity(State.READY);
        Outcome<?, ?, ?> foreignRoute = (Outcome<?, ?, ?>) new Outcome.Failed(
                entity, State.NEW, Id.PREPARE, State.READY, Id.RECOVER, Flag.ON, Reason.BOOM.text(), Optional.empty(),
                List.of(), List.of());
        assertEquals(notOfTheMachine(Property.STATES, State.class, List.of(State.NEW, Flag.ON, State.READY)),
                assertThrows(IllegalArgumentException.class,
                        () -> CheckedTypes.outcome(TestDomain.KEY, foreignRoute)).getMessage());
        Outcome<?, ?, ?> foreignTransition = (Outcome<?, ?, ?>) new Outcome.Rejected(
                entity, State.NEW, Flag.ON, FORBIDDEN, RejectionKind.NO_TRANSITION, Optional.empty());
        assertEquals(notOfTheMachine(Property.TRANSITIONS, Id.class, Optional.of(Flag.ON)),
                assertThrows(IllegalArgumentException.class,
                        () -> CheckedTypes.outcome(TestDomain.KEY, foreignTransition)).getMessage());
    }

    /**
     * A failed outcome names a second identifier of the machine, the recovery edge it was routed through, and
     * the typed outcome the check returns fails with a {@link ClassCastException} wherever that identifier is
     * read as the machine's own. Only a raw construction can carry a foreign one, and it is refused like the
     * other values the key describes, while a recovery identifier of the machine passes and the outcome comes
     * back as it was.
     */
    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void aForeignRecoveryIdentifierIsNeverCast() {
        Entity entity = entity(State.READY);
        Outcome<?, ?, ?> own = new Outcome.Failed<>(entity, State.NEW, Id.PREPARE, State.READY, Id.RECOVER,
                State.FAILED, Reason.BOOM.text(), Optional.empty(), List.of(), List.of());
        assertSame(own, CheckedTypes.outcome(TestDomain.KEY, own));
        Outcome<?, ?, ?> foreignRecovery = (Outcome<?, ?, ?>) new Outcome.Failed(
                entity, State.NEW, Id.PREPARE, State.READY, Switch.FLIP, State.FAILED, Reason.BOOM.text(),
                Optional.empty(),
                List.of(), List.of());
        assertEquals(notOfTheMachine(Property.TRANSITIONS, Id.class, Switch.FLIP),
                assertThrows(IllegalArgumentException.class,
                        () -> CheckedTypes.outcome(TestDomain.KEY, foreignRecovery)).getMessage());
    }

    @Test
    void anOutcomeInsideAManuallyBuiltDoneIsCheckedWhenItIsRead() {
        Entity entity = entity(State.READY);
        Outcome<Entity, Flag, Switch> corrupt =
                new Outcome.Applied<>(entity, Flag.OFF, Switch.FLIP, Flag.ON, List.of(), List.of());
        ReactionAssert<Entity, State, Id> view =
                single(new Reaction.Done(TestDomain.KEY, entity, corrupt), entity);
        assertThrows(IllegalArgumentException.class, () -> view.isDone().outcome());
    }

    // --- the two outcome views that open these ones ---------------------------------------------------

    @Test
    void anAppliedOutcomeExposesItsReactions() {
        Entity entity = entity(State.READY);
        Outcome<Entity, State, Id> outcome = new Outcome.Applied<>(entity, State.NEW, Id.PREPARE, State.READY,
                List.of(), List.of(done(entity, applied(entity))));
        ReactionsAssert reactions = OutcomeAssert.assertThat(outcome).isApplied().reactions();
        assertSame(reactions, reactions.hasSize(1));
        reactions.forEntity(TestDomain.KEY, entity).single().isDone().outcome().isApplied();
    }

    @Test
    void aFailedOutcomeExposesItsReactions() {
        Entity entity = entity(State.READY);
        List<TransitionRecord<?, ?, ?>> records = List.of();
        Reaction.Aborted aborted =
                new Reaction.Aborted(TestDomain.KEY, entity, new IllegalStateException(Reason.DOWN.text()));
        Outcome<Entity, State, Id> outcome = new Outcome.Failed<>(entity, State.NEW, Id.PREPARE, State.READY,
                Id.RECOVER, State.FAILED, Reason.BOOM.text(), Optional.empty(), records, List.of(aborted));
        ReactionsAssert reactions = OutcomeAssert.assertThat(outcome).isFailed().reactions();
        reactions.hasSize(1);
        assertThrows(GraphAssertionError.class, reactions::hasNoAborted);
        reactions.forEntity(TestDomain.KEY, entity).single().isAborted()
                .hasCause(IllegalStateException.class);
    }

    @Test
    void anOutcomeWithoutReactionsExposesAnEmptyView() {
        Entity entity = entity(State.READY);
        Outcome<Entity, State, Id> outcome = new Outcome.Applied<>(entity, State.NEW, Id.PREPARE, State.READY,
                List.of(), List.of());
        OutcomeAssert.assertThat(outcome).isApplied().reactions().isEmpty();
    }

    /**
     * A subject built by hand may hold a null; the view skips it, since it is neither an aborted reaction, nor a
     * source of nested ones, nor selected by any entity, and never crashes on it.
     */
    @Test
    void aNullReactionInTheSubjectIsNeverACrash() {
        Entity entity = entity(State.READY);
        ReactionsAssert view =
                ReactionsAssert.assertThat(new ArrayList<>(Arrays.asList(done(entity, applied(entity)), null)));
        assertSame(view, view.hasSize(2));
        assertSame(view, view.hasNoAborted());
        assertSame(view, view.hasNoAbortedRecursively());
        view.forEntity(TestDomain.KEY, entity).single().isDone().outcome().isApplied().movedTo(State.READY);
    }

    // --- null subjects: one case per expectation whose subject can be absent --------------------------

    @Test
    void nullSubjectFailsHasSize() {
        List<Reaction> none = null;
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> ReactionsAssert.assertThat(none).hasSize(1)), Context.REACTIONS, Property.SIZE, 1, null);
    }

    @Test
    void nullSubjectFailsIsEmpty() {
        List<Reaction> none = null;
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> ReactionsAssert.assertThat(none).isEmpty()), Context.REACTIONS, Property.SIZE, 0, null);
    }

    @Test
    void nullSubjectFailsHasNoAborted() {
        List<Reaction> none = null;
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> ReactionsAssert.assertThat(none).hasNoAborted()),
                Context.REACTIONS, Property.ABORTED_REACTION, Reported.NONE, null);
    }

    @Test
    void nullSubjectFailsHasNoAbortedRecursively() {
        List<Reaction> none = null;
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> ReactionsAssert.assertThat(none).hasNoAbortedRecursively()),
                Context.REACTIONS, Property.ABORTED_REACTION, Reported.NONE, null);
    }

    @Test
    void nullSubjectFailsForEntity() {
        List<Reaction> none = null;
        Entity entity = entity(State.READY);
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> ReactionsAssert.assertThat(none).forEntity(TestDomain.KEY, entity)),
                Context.REACTIONS, Property.ENTITY_REACTIONS, entity, null);
    }

    // --- null arguments stay programming errors -------------------------------------------------------

    @Test
    void aNullRequiredArgumentIsAnArgumentErrorEvenWhenTheSubjectIsNull() {
        List<Reaction> none = null;
        Entity entity = entity(State.READY);
        assertEquals(ArgumentError.NULL_KEY.message(), assertThrows(NullPointerException.class,
                () -> ReactionsAssert.assertThat(none).forEntity(null, entity)).getMessage());
        assertEquals(ArgumentError.NULL_ENTITY.message(), assertThrows(NullPointerException.class,
                () -> ReactionsAssert.assertThat(none).forEntity(TestDomain.KEY, null)).getMessage());
    }

    @Test
    void aNullExpectedCauseIsAnArgumentError() {
        Entity entity = entity(State.READY);
        AbortedReactionAssert<Entity, State, Id> view = single(
                new Reaction.Aborted(TestDomain.KEY, entity, new IllegalStateException(Reason.DOWN.text())), entity)
                .isAborted();
        assertEquals(ArgumentError.NULL_EXPECTED.message(),
                assertThrows(NullPointerException.class, () -> view.hasCause(null)).getMessage());
        assertEquals(ArgumentError.NULL_EXPECTED.message(),
                assertThrows(NullPointerException.class, () -> view.hasCauseSameAs(null)).getMessage());
    }

    @Test
    void aNullArgumentOfTheLocalizedCastIsAnArgumentError() {
        Entity entity = entity(State.READY);
        assertEquals(ArgumentError.NULL_KEY.message(), assertThrows(NullPointerException.class,
                () -> CheckedTypes.outcome(null, applied(entity))).getMessage());
        assertEquals(ArgumentError.NULL_OUTCOME.message(), assertThrows(NullPointerException.class,
                () -> CheckedTypes.outcome(TestDomain.KEY, null)).getMessage());
    }

    // --- against the real engine ----------------------------------------------------------------------

    /**
     * The watch fires, the owner's action throws, and the abort is reported on the commit that triggered it
     * instead of propagating: the parcel keeps the state it committed and the shipment keeps the one it had.
     */
    @Test
    void aReactionThatAbortsIsReportedOnTheCommitThatTriggeredIt() {
        Shipment shipment = new Shipment(EntityId.SHIPMENT.text(), ShipmentStatus.OPEN);
        Parcel parcel = new Parcel(EntityId.PARCEL.text(), ParcelStatus.LOADING, Optional.of(shipment));
        sendShipment = (TransitionContext<Shipment, ShipmentStatus, Sending> ctx) -> {
            throw new IllegalStateException("the carrier is down");
        };

        try (MachineRegistry registry = registry()) {
            Outcome<Parcel, ParcelStatus, Loading> outcome =
                    registry.of(PARCELS).execute(parcel, Loading.LOAD);
            ReactionsAssert reactions = OutcomeAssert.assertThat(outcome).isApplied()
                    .movedTo(ParcelStatus.LOADED).reactions();
            reactions.hasSize(1);
            assertThrows(GraphAssertionError.class, reactions::hasNoAborted);
            reactions.forEntity(SHIPMENTS, shipment).single().isAborted()
                    .hasCause(TransitionAbortedException.class);
            assertEquals(ParcelStatus.LOADED, parcel.status());
            assertEquals(ShipmentStatus.OPEN, shipment.status());
        }
    }

    /** The owner cannot even be read, so the abort is attributed to the peer that moved, not to the owner. */
    @Test
    void anOwnerThatCannotBeReadKeepsThePeersKey() {
        Shipment shipment = new Shipment(EntityId.SHIPMENT.text(), null);
        Parcel parcel = new Parcel(EntityId.PARCEL.text(), ParcelStatus.LOADING, Optional.of(shipment));

        try (MachineRegistry registry = registry()) {
            Outcome<Parcel, ParcelStatus, Loading> outcome =
                    registry.of(PARCELS).execute(parcel, Loading.LOAD);
            ReactionsAssert reactions = OutcomeAssert.assertThat(outcome).isApplied().reactions();
            reactions.hasSize(1);
            reactions.forEntity(SHIPMENTS, shipment).hasSize(0);
            reactions.forEntity(PARCELS, parcel).single().isAborted()
                    .hasCause(UninitializedStateException.class);
        }
    }

    /** The watch runs and no rule matches, which is a completed re-evaluation carrying an ignored outcome. */
    @Test
    void aWatchThatMatchesNoRuleIsADoneReactionWithAnIgnoredOutcome() {
        Shipment shipment = new Shipment(EntityId.SHIPMENT.text(), ShipmentStatus.OPEN);
        Parcel first = new Parcel(EntityId.PARCEL.text(), ParcelStatus.LOADING, Optional.of(shipment));
        Parcel second = new Parcel(EntityId.OTHER_PARCEL.text(), ParcelStatus.LOADING, Optional.of(shipment));
        // Building a parcel registers it with its shipment, and this second one stays loading, so no rule holds.
        assertEquals(List.of(first, second), shipment.parcels());

        try (MachineRegistry registry = registry()) {
            Outcome<Parcel, ParcelStatus, Loading> outcome =
                    registry.of(PARCELS).execute(first, Loading.LOAD);
            ReactionsAssert reactions = OutcomeAssert.assertThat(outcome).isApplied().reactions();
            reactions.hasNoAbortedRecursively();
            reactions.forEntity(SHIPMENTS, shipment).single().isDone().outcome()
                    .isIgnored().hasRecordedState(ShipmentStatus.OPEN).hasEntitySameAs(shipment);
            assertEquals(ShipmentStatus.OPEN, shipment.status());
        }
    }

    /** The rule matches, so the reaction carries the owner's own applied outcome and its hops. */
    @Test
    void aWatchThatMatchesCarriesTheOwnersAppliedOutcome() {
        Shipment shipment = new Shipment(EntityId.SHIPMENT.text(), ShipmentStatus.OPEN);
        Parcel parcel = new Parcel(EntityId.PARCEL.text(), ParcelStatus.LOADING, Optional.of(shipment));

        try (MachineRegistry registry = registry()) {
            Outcome<Parcel, ParcelStatus, Loading> outcome =
                    registry.of(PARCELS).execute(parcel, Loading.LOAD);
            ReactionsAssert reactions = OutcomeAssert.assertThat(outcome).isApplied().reactions();
            reactions.hasNoAborted().hasNoAbortedRecursively();
            reactions.forEntity(SHIPMENTS, shipment).single().isDone().outcome()
                    .isApplied().movedTo(ShipmentStatus.SENT)
                    .records().forEntity(SHIPMENTS, shipment).single()
                    .from(ShipmentStatus.OPEN).to(ShipmentStatus.SENT).hasActionNamed(SEND_SHIPMENT);
            assertEquals(ShipmentStatus.SENT, shipment.status());
        }
    }

    // --- fixtures --------------------------------------------------------------------------------------

    private static final MachineKey<Other, Flag, Switch> OTHERS =
            MachineKey.of(Other.class, Flag.class, Switch.class);
    private static final MachineKey<Entity, Shelf, Stow> SHELVES =
            MachineKey.of(Entity.class, Shelf.class, Stow.class);
    private static final MachineKey<Shipment, ShipmentStatus, Sending> SHIPMENTS =
            MachineKey.of(Shipment.class, ShipmentStatus.class, Sending.class);
    private static final MachineKey<Parcel, ParcelStatus, Loading> PARCELS =
            MachineKey.of(Parcel.class, ParcelStatus.class, Loading.class);

    /**
     * States of the machine over {@link Other}, whose key is not {@code TestDomain.KEY}: a selection by
     * {@code TestDomain.KEY} skips its reactions, and a cast to that key refuses its outcomes.
     */
    enum Flag { OFF, ON }

    /** Transition identifiers of the machine over {@link Flag}. */
    enum Switch { FLIP }

    /** Entity of a second machine, so a selection has something of another key to skip. */
    record Other(String id) { }

    /**
     * A second state enum of {@link Entity}, which makes it the entity of a second machine: a registry holds at
     * most one machine per entity class and state enum.
     */
    enum Shelf { OUT, IN }

    /** Transition identifiers of the machine over {@link Shelf}. */
    enum Stow { PUT_AWAY }

    /** States of {@link Shipment}: the machine that watches. */
    enum ShipmentStatus { OPEN, SENT }

    /** Transition identifiers of the shipment machine. */
    enum Sending { SEND }

    /** States of {@link Parcel}: the machine that is watched. */
    enum ParcelStatus { LOADING, LOADED }

    /** Transition identifiers of the parcel machine. */
    enum Loading { LOAD }

    /** Owner entity of the engine cases; its parcels register themselves as they are built. */
    @Getter(AccessLevel.PACKAGE)
    @AllArgsConstructor(access = AccessLevel.PACKAGE)
    static final class Shipment {

        private final String id;
        private final List<Parcel> parcels = new ArrayList<>();
        private ShipmentStatus status;

        void setStatus(ShipmentStatus status) { this.status = status; }
    }

    /** Peer entity of the engine cases: moving one re-evaluates its shipment. */
    @Getter(AccessLevel.PACKAGE)
    static final class Parcel {

        private final String id;
        private final Optional<Shipment> shipment;
        private ParcelStatus status;

        Parcel(String id, ParcelStatus status, Optional<Shipment> shipment) {
            this.id = id;
            this.status = status;
            this.shipment = shipment;
            shipment.ifPresent((Shipment owner) -> owner.parcels().add(this));
        }

        void setStatus(ParcelStatus status) { this.status = status; }
    }

    private TransitionAction<Shipment, ShipmentStatus, Sending> sendShipment =
            (TransitionContext<Shipment, ShipmentStatus, Sending> ctx) -> ActionOutcome.ok();

    private MachineRegistry registry() {
        GraphDefinition<Shipment, ShipmentStatus, Sending> shipments = StateGraph.define(SHIPMENTS)
                .initial(ShipmentStatus.OPEN).terminal(ShipmentStatus.SENT)
                .statePolicy(ShipmentStatus.OPEN, "an open shipment only sends")
                .transition(Sending.SEND, ShipmentStatus.OPEN, ShipmentStatus.SENT)
                    .action(SEND_SHIPMENT,
                            (TransitionContext<Shipment, ShipmentStatus, Sending> ctx) -> sendShipment.process(ctx))
                    .endTransition()
                .watch(ShipmentStatus.OPEN, PARCELS, Shipment::parcels, Parcel::shipment)
                    .when(allIn(ParcelStatus.LOADED)).execute(Sending.SEND)
                    .endWatch()
                .build();
        GraphDefinition<Parcel, ParcelStatus, Loading> parcels = StateGraph.define(PARCELS)
                .initial(ParcelStatus.LOADING).terminal(ParcelStatus.LOADED)
                .statePolicy(ParcelStatus.LOADING, "a loading parcel only loads")
                .transition(Loading.LOAD, ParcelStatus.LOADING, ParcelStatus.LOADED).endTransition()
                .build();
        return MachineRegistry.builder()
                .add(StateMachines.from(shipments)
                        .state(Shipment::status, Shipment::setStatus).identity(Shipment::id))
                .add(StateMachines.from(parcels)
                        .state(Parcel::status, Parcel::setStatus).identity(Parcel::id))
                .build();
    }

    /** A cause whose every instance calls itself equal, so {@code equals} and {@code ==} disagree on it. */
    static final class EqualCause extends RuntimeException {

        EqualCause() {
            super("equal");
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof EqualCause;
        }

        @Override
        public int hashCode() {
            return 1;
        }
    }

    /**
     * {@code depth} nested outcomes where every level holds the SAME child outcome twice: linear to build
     * and to visit once, and 2^depth paths down to the innermost outcome for anything that visits a shared
     * outcome twice.
     */
    private static Outcome<Entity, State, Id> sharedChain(Entity entity, int depth) {
        Outcome<Entity, State, Id> level = applied(entity);
        for (int step = 0; step < depth; step++) {
            Reaction.Done child = done(entity, level);
            level = new Outcome.Applied<>(entity, State.NEW, Id.PREPARE, State.READY, List.of(),
                    List.of(child, child));
        }
        return level;
    }

    private static Outcome.Applied<Entity, State, Id> applied(Entity entity) {
        return new Outcome.Applied<>(entity, State.NEW, Id.PREPARE, State.READY, List.of(), List.of());
    }

    private static Reaction.Done done(Entity entity, Outcome<?, ?, ?> outcome) {
        return new Reaction.Done(TestDomain.KEY, entity, outcome);
    }

    /** The answer about an outcome whose {@code part} is {@code actual} where the machine's key names {@code expected}. */
    private static String notOfTheMachine(Property part, Object expected, Object actual) {
        return "outcome does not belong to the machine: " + part + " expected " + expected + " but was " + actual;
    }

    private static ReactionAssert<Entity, State, Id> single(Reaction reaction, Entity entity) {
        return ReactionsAssert.assertThat(List.of(reaction)).forEntity(TestDomain.KEY, entity).single();
    }
}
