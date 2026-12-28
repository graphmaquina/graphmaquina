package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.RecoveryFixtures.PUBLISH_ACTION;
import static io.github.graphmaquina.fixtures.SharedReasons.NOT_READY;
import static io.github.graphmaquina.runtime.GivenReasons.ADAPTER_BUG;
import static io.github.graphmaquina.runtime.GivenReasons.ENTRY_REFUSED;
import static io.github.graphmaquina.runtime.GivenReasons.INVARIANT_BROKEN;
import static io.github.graphmaquina.runtime.Publications.CONNECTION_RESET;
import static io.github.graphmaquina.runtime.Publications.GARBLED_BODY;
import static io.github.graphmaquina.runtime.Publications.PROVIDER_DOWN;
import static io.github.graphmaquina.runtime.Publications.READ_TIMED_OUT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.ActionRef;
import io.github.graphmaquina.api.FailureKind;
import io.github.graphmaquina.api.RecoveryRule;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.api.TransitionSpec;
import io.github.graphmaquina.error.StateMachineException;
import io.github.graphmaquina.fixtures.RecoveryFixtures.InvalidResponseException;
import io.github.graphmaquina.fixtures.RecoveryFixtures.PublicationFailures;
import io.github.graphmaquina.fixtures.RecoveryFixtures.ServiceUnavailableException;
import io.github.graphmaquina.fixtures.RecoveryFixtures.Ticket;
import io.github.graphmaquina.fixtures.RecoveryFixtures.TicketChange;
import io.github.graphmaquina.fixtures.RecoveryFixtures.TicketState;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import org.junit.jupiter.api.Test;

/**
 * The selector on edges built by hand, without a machine. A failure the action returned takes the rule of its very
 * failure kind, and any other one the fallback, whatever the order of the rules and whatever types they list. A
 * thrown one is admitted when a declared type accepts it and it is not excluded, and then takes the route of the most
 * specific declared type, wherever and in whatever order it was declared.
 */
class RecoverySelectorTest {

    /** A failure kind no rule of these edges declares. */
    record Postponed() implements FailureKind { }

    private static final ActionRef<Ticket, TicketState,
            TicketChange> PUBLISH = new ActionRef.Sync<>(PUBLISH_ACTION,
            (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> ActionOutcome.ok());

    private static final RecoveryRule<TicketChange> RETRY_WHEN_UNAVAILABLE =
            new RecoveryRule<>(PublicationFailures.Unavailable.class, TicketChange.SCHEDULE_RETRY,
                    List.of(ServiceUnavailableException.class), false);

    private static final RecoveryRule<TicketChange> RECORD_WHEN_REJECTED = new RecoveryRule<>(
            PublicationFailures.Rejected.class, TicketChange.RECORD_REJECTION, List.of(), false);

    /** READY -PUBLISH-> PUBLISHED with a synchronous action, {@code onFailure}, {@code failsOn} and {@code rules}. */
    private static TransitionSpec<Ticket, TicketState, TicketChange> publish(
            Optional<TicketChange> onFailure, List<Class<? extends Throwable>> failsOn,
            List<RecoveryRule<TicketChange>> rules) {
        return new TransitionSpec<>(TicketState.READY, TicketChange.PUBLISH, TicketState.PUBLISHED,
                Optional.of(PUBLISH), List.of(), onFailure, failsOn, Optional.empty(), Optional.empty(), rules,
                false, false);
    }

    /** READY -PUBLISH-> PUBLISHED whose onFailure is declared as continuing or not. */
    private static TransitionSpec<Ticket, TicketState, TicketChange> publishWithOnFailure(boolean continues,
            List<RecoveryRule<TicketChange>> rules) {
        return new TransitionSpec<>(TicketState.READY, TicketChange.PUBLISH, TicketState.PUBLISHED,
                Optional.of(PUBLISH), List.of(), Optional.of(TicketChange.MARK_INTEGRATION_FAILED),
                List.of(InvalidResponseException.class), Optional.empty(), Optional.empty(), rules, false, continues);
    }

    private static Optional<Class<? extends FailureKind>> kind(Class<? extends FailureKind> kind) {
        return Optional.of(kind);
    }

    private static RecoverySelector.Route<TicketChange> route(TicketChange recovery,
                                                              Class<? extends FailureKind> kind) {
        return new RecoverySelector.Route<>(Optional.of(recovery), Optional.of(kind), false);
    }

    private static RecoverySelector.Route<TicketChange> fallback(Optional<TicketChange> recovery) {
        return new RecoverySelector.Route<>(recovery, Optional.empty(), false);
    }

    @Test
    void aReturnedFailureTakesTheRuleOfItsFailureKindInEitherOrderOfTheRules() {
        for (List<RecoveryRule<TicketChange>> rules : List.of(List.of(RETRY_WHEN_UNAVAILABLE, RECORD_WHEN_REJECTED),
                List.of(RECORD_WHEN_REJECTED, RETRY_WHEN_UNAVAILABLE))) {
            TransitionSpec<Ticket, TicketState, TicketChange> edge =
                    publish(Optional.of(TicketChange.MARK_INTEGRATION_FAILED), List.of(), rules);
            assertEquals(Optional.of(TicketChange.SCHEDULE_RETRY),
                    RecoverySelector.returned(edge, kind(PublicationFailures.Unavailable.class)).recovery());
            assertEquals(Optional.of(TicketChange.RECORD_REJECTION),
                    RecoverySelector.returned(edge, kind(PublicationFailures.Rejected.class)).recovery());
        }
    }

    /** A rule never takes a failure returned without a kind, nor one of a kind it does not declare. */
    @Test
    void anyOtherReturnedFailureTakesTheFallback() {
        TransitionSpec<Ticket, TicketState, TicketChange> edge =
                publish(Optional.of(TicketChange.MARK_INTEGRATION_FAILED), List.of(),
                        List.of(RETRY_WHEN_UNAVAILABLE, RECORD_WHEN_REJECTED));
        assertEquals(Optional.of(TicketChange.MARK_INTEGRATION_FAILED),
                RecoverySelector.returned(edge, Optional.empty()).recovery());
        assertEquals(Optional.of(TicketChange.MARK_INTEGRATION_FAILED),
                RecoverySelector.returned(edge, kind(Postponed.class)).recovery());
    }

    /** Without a fallback, only a rule's own kind selects anything. */
    @Test
    void withoutAFallbackOnlyARuleOfTheKindSelectsARecovery() {
        TransitionSpec<Ticket, TicketState, TicketChange> edge =
                publish(Optional.empty(), List.of(), List.of(RETRY_WHEN_UNAVAILABLE));
        assertEquals(Optional.of(TicketChange.SCHEDULE_RETRY),
                RecoverySelector.returned(edge, kind(PublicationFailures.Unavailable.class)).recovery());
        assertEquals(Optional.empty(),
                RecoverySelector.returned(edge, kind(PublicationFailures.Rejected.class)).recovery());
        assertEquals(Optional.empty(), RecoverySelector.returned(edge, Optional.empty()).recovery());
    }

    /** An edge without rules behaves as before rules existed: every returned failure takes onFailure, if any. */
    @Test
    void anEdgeWithoutRulesSendsEveryReturnedFailureToItsFallback() {
        TransitionSpec<Ticket, TicketState, TicketChange> routed =
                publish(Optional.of(TicketChange.MARK_INTEGRATION_FAILED), List.of(), List.of());
        assertEquals(Optional.of(TicketChange.MARK_INTEGRATION_FAILED),
                RecoverySelector.returned(routed, kind(PublicationFailures.Unavailable.class)).recovery());
        TransitionSpec<Ticket, TicketState, TicketChange> unrouted = publish(Optional.empty(), List.of(), List.of());
        assertEquals(Optional.empty(),
                RecoverySelector.returned(unrouted, kind(PublicationFailures.Unavailable.class)).recovery());
    }

    @Test
    void aContinuingRuleRouteContinues() {
        RecoveryRule<TicketChange> continuing = new RecoveryRule<>(PublicationFailures.Unavailable.class,
                TicketChange.SCHEDULE_RETRY, List.of(ServiceUnavailableException.class), true);
        TransitionSpec<Ticket, TicketState, TicketChange> edge = publishWithOnFailure(false, List.of(continuing));
        assertEquals(new RecoverySelector.Route<>(Optional.of(TicketChange.SCHEDULE_RETRY),
                kind(PublicationFailures.Unavailable.class), true),
                RecoverySelector.returned(edge, kind(PublicationFailures.Unavailable.class)));
        assertEquals(new RecoverySelector.Route<>(Optional.of(TicketChange.SCHEDULE_RETRY),
                kind(PublicationFailures.Unavailable.class), true),
                RecoverySelector.thrown(edge, new ServiceUnavailableException(PROVIDER_DOWN)));
    }

    @Test
    void aStoppingRuleRouteStops() {
        TransitionSpec<Ticket, TicketState, TicketChange> edge = publishWithOnFailure(true,
                List.of(RETRY_WHEN_UNAVAILABLE));
        assertFalse(RecoverySelector.returned(edge, kind(PublicationFailures.Unavailable.class)).continueChain());
        assertFalse(RecoverySelector.thrown(edge, new ServiceUnavailableException(PROVIDER_DOWN)).continueChain());
    }

    @Test
    void onFailureContinuesFollowsTheEdge() {
        for (boolean continues : List.of(true, false)) {
            TransitionSpec<Ticket, TicketState, TicketChange> edge =
                    publishWithOnFailure(continues, List.of(RETRY_WHEN_UNAVAILABLE));
            assertEquals(continues, RecoverySelector.returned(edge, Optional.empty()).continueChain());
            assertEquals(continues,
                    RecoverySelector.thrown(edge, new InvalidResponseException(GARBLED_BODY)).continueChain());
        }
    }

    /** The kind has no rule, so onFailure takes it, and the flag of a rule that declares another kind is not used. */
    @Test
    void aReturnedKindWithoutRuleTakesOnFailuresFlag() {
        RecoveryRule<TicketChange> continuing = new RecoveryRule<>(PublicationFailures.Unavailable.class,
                TicketChange.SCHEDULE_RETRY, List.of(), true);
        TransitionSpec<Ticket, TicketState, TicketChange> stopping = publishWithOnFailure(false, List.of(continuing));
        assertEquals(new RecoverySelector.Route<>(Optional.of(TicketChange.MARK_INTEGRATION_FAILED),
                kind(Postponed.class), false), RecoverySelector.returned(stopping, kind(Postponed.class)));
        TransitionSpec<Ticket, TicketState, TicketChange> continuingEdge =
                publishWithOnFailure(true, List.of(RETRY_WHEN_UNAVAILABLE));
        assertTrue(RecoverySelector.returned(continuingEdge, kind(Postponed.class)).continueChain());
    }

    /** A rule's types admit a throwable as failsOn's do, and nothing else does. */
    @Test
    void aThrowableIsAdmittedOnlyByATypeTheEdgeDeclares() {
        TransitionSpec<Ticket, TicketState, TicketChange> edge =
                publish(Optional.of(TicketChange.MARK_INTEGRATION_FAILED), List.of(InvalidResponseException.class),
                        List.of(RETRY_WHEN_UNAVAILABLE));
        assertTrue(RecoverySelector.admits(edge, new ServiceUnavailableException(PROVIDER_DOWN)));
        assertTrue(RecoverySelector.admits(edge, new InvalidResponseException(GARBLED_BODY)));
        assertFalse(RecoverySelector.admits(edge, new IllegalStateException(ADAPTER_BUG)));
    }

    /**
     * Exclusion comes before the declarations: an edge built by hand whose failsOn lists Throwable itself, and whose
     * rule accepts every IllegalStateException, still admits no Error, no CancellationException, which extends
     * IllegalStateException, and no library exception.
     */
    @Test
    void anExcludedThrowableIsNeverAdmittedWhateverTheEdgeDeclares() {
        TransitionSpec<Ticket, TicketState, TicketChange> edge =
                publish(Optional.of(TicketChange.MARK_INTEGRATION_FAILED), List.of(Throwable.class),
                        List.of(new RecoveryRule<>(PublicationFailures.Unavailable.class, TicketChange.SCHEDULE_RETRY,
                                List.of(IllegalStateException.class), false)));
        assertFalse(RecoverySelector.admits(edge, new AssertionError(INVARIANT_BROKEN)));
        assertFalse(RecoverySelector.admits(edge, new CancellationException("cancelled")));
        assertFalse(RecoverySelector.admits(edge, new StateMachineException(ENTRY_REFUSED)));
        assertTrue(RecoverySelector.admits(edge, new IllegalStateException(NOT_READY.text())));
        assertTrue(RecoverySelector.admits(edge, new IOException(CONNECTION_RESET)));
    }

    @Test
    void betweenRulesTheSubclassWinsInEitherOrder() {
        RecoveryRule<TicketChange> broad = new RecoveryRule<>(PublicationFailures.Unavailable.class,
                TicketChange.SCHEDULE_RETRY, List.of(IOException.class), false);
        RecoveryRule<TicketChange> narrow = new RecoveryRule<>(PublicationFailures.Rejected.class,
                TicketChange.RECORD_REJECTION, List.of(SocketTimeoutException.class), false);
        for (List<RecoveryRule<TicketChange>> rules : List.of(List.of(broad, narrow), List.of(narrow, broad))) {
            TransitionSpec<Ticket, TicketState, TicketChange> edge = publish(Optional.empty(), List.of(), rules);
            assertEquals(route(TicketChange.RECORD_REJECTION, PublicationFailures.Rejected.class),
                    RecoverySelector.thrown(edge, new SocketTimeoutException(READ_TIMED_OUT)));
            assertEquals(route(TicketChange.SCHEDULE_RETRY, PublicationFailures.Unavailable.class),
                    RecoverySelector.thrown(edge, new IOException(CONNECTION_RESET)));
        }
    }

    /**
     * With the subtype in failsOn and the supertype in a rule, and the other way round, the more specific declaration
     * wins wherever it sits.
     */
    @Test
    void theMostSpecificTypeWinsBetweenARuleAndFailsOn() {
        TransitionSpec<Ticket, TicketState, TicketChange> failsOnSubtype = publish(
                Optional.of(TicketChange.MARK_INTEGRATION_FAILED), List.of(SocketTimeoutException.class),
                List.of(new RecoveryRule<>(PublicationFailures.Unavailable.class, TicketChange.SCHEDULE_RETRY,
                        List.of(IOException.class), false)));
        assertEquals(fallback(Optional.of(TicketChange.MARK_INTEGRATION_FAILED)),
                RecoverySelector.thrown(failsOnSubtype, new SocketTimeoutException(READ_TIMED_OUT)));
        assertEquals(route(TicketChange.SCHEDULE_RETRY, PublicationFailures.Unavailable.class),
                RecoverySelector.thrown(failsOnSubtype, new IOException(CONNECTION_RESET)));

        TransitionSpec<Ticket, TicketState, TicketChange> ruleSubtype = publish(
                Optional.of(TicketChange.MARK_INTEGRATION_FAILED), List.of(IOException.class),
                List.of(new RecoveryRule<>(PublicationFailures.Unavailable.class, TicketChange.SCHEDULE_RETRY,
                        List.of(SocketTimeoutException.class), false)));
        assertEquals(route(TicketChange.SCHEDULE_RETRY, PublicationFailures.Unavailable.class),
                RecoverySelector.thrown(ruleSubtype, new SocketTimeoutException(READ_TIMED_OUT)));
        assertEquals(fallback(Optional.of(TicketChange.MARK_INTEGRATION_FAILED)),
                RecoverySelector.thrown(ruleSubtype, new IOException(CONNECTION_RESET)));
    }

    /** A failsOn type that wins routes to onFailure, repeated or not, and to nothing when there is no onFailure. */
    @Test
    void aFailsOnTypeThatWinsTakesTheFallbackWithoutAKind() {
        TransitionSpec<Ticket, TicketState, TicketChange> repeated = publish(
                Optional.of(TicketChange.MARK_INTEGRATION_FAILED),
                List.of(InvalidResponseException.class, InvalidResponseException.class),
                List.of(RETRY_WHEN_UNAVAILABLE));
        assertEquals(fallback(Optional.of(TicketChange.MARK_INTEGRATION_FAILED)),
                RecoverySelector.thrown(repeated, new InvalidResponseException(GARBLED_BODY)));
        TransitionSpec<Ticket, TicketState, TicketChange> unrouted =
                publish(Optional.empty(), List.of(InvalidResponseException.class), List.of(RETRY_WHEN_UNAVAILABLE));
        assertEquals(fallback(Optional.empty()),
                RecoverySelector.thrown(unrouted, new InvalidResponseException(GARBLED_BODY)));
        assertEquals(route(TicketChange.SCHEDULE_RETRY, PublicationFailures.Unavailable.class),
                RecoverySelector.thrown(unrouted, new ServiceUnavailableException(PROVIDER_DOWN)));
    }

    /**
     * With a type of a rule between two types of failsOn, the narrowest one wins, so the rule loses to the failsOn
     * type below it, in either order of failsOn.
     */
    @Test
    void aRuleBetweenTwoFailsOnTypesLosesToTheNarrowerOne() {
        RecoveryRule<TicketChange> between = new RecoveryRule<>(PublicationFailures.Unavailable.class,
                TicketChange.SCHEDULE_RETRY, List.of(InterruptedIOException.class), false);
        for (List<Class<? extends Throwable>> failsOn : List.of(
                List.<Class<? extends Throwable>>of(IOException.class, SocketTimeoutException.class),
                List.<Class<? extends Throwable>>of(SocketTimeoutException.class, IOException.class))) {
            TransitionSpec<Ticket, TicketState, TicketChange> edge =
                    publish(Optional.of(TicketChange.MARK_INTEGRATION_FAILED), failsOn, List.of(between));
            assertEquals(fallback(Optional.of(TicketChange.MARK_INTEGRATION_FAILED)),
                    RecoverySelector.thrown(edge, new SocketTimeoutException(READ_TIMED_OUT)));
            assertEquals(route(TicketChange.SCHEDULE_RETRY, PublicationFailures.Unavailable.class),
                    RecoverySelector.thrown(edge, new InterruptedIOException("read interrupted")));
        }
    }
}
