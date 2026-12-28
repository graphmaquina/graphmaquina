package io.github.graphmaquina.api;

import static io.github.graphmaquina.fixtures.DocStatus.DRAFT;
import static io.github.graphmaquina.fixtures.DocStatus.REVIEW;
import static io.github.graphmaquina.fixtures.DocTransition.SUBMIT;
import static io.github.graphmaquina.fixtures.Keys.DOCS;
import static io.github.graphmaquina.fixtures.SharedReasons.CLOSED;
import static io.github.graphmaquina.fixtures.SharedTexts.BOOM;
import static io.github.graphmaquina.fixtures.SharedTexts.REVIEWER_UNAVAILABLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.name.GuardName;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/**
 * The entries of a trail are values: each refuses a null component, naming it, and compares by its components. A
 * {@code Failed} entry prints its failure's exception as that exception prints itself.
 */
class FlowEntryTest {

    /** The words that the entries of these tests give, as a failure and as a refusal. */
    @Getter
    @RequiredArgsConstructor
    private enum Reason implements RejectionReason {
        R("r");

        private final String text;
    }

    private static final Instant AT = Instant.ofEpochSecond(1);
    private static final String REASON = Reason.R.text();
    private static final RejectionReason REJECTION = Reason.R;

    private static TransitionRecord<Doc, ?, ?> record(Doc doc) {
        return new TransitionRecord<>(DOCS, doc, DRAFT, SUBMIT, REVIEW, TransitionKind.MOVE, Optional.empty(), 0);
    }

    private static SubmachineStart<Doc, ?, ?> start(Doc child, Doc parent) {
        return new SubmachineStart<>(DOCS, child, DRAFT, DRAFT, DOCS, parent, REVIEW, 0);
    }

    /** The components that the entries of a trail are made of. */
    private enum Component {
        HOP, RECOVERY, AT, FAILED, REASON, CAUSE, KIND, START, KEY, ENTITY, FROM, TRANSITION, DETAIL, GUARD, FAILURE;

        /** The component as the message of a refusal spells it. */
        private String text() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** A call that makes an entry, or the recovery that a hop holds, with null for one of its components. */
    private record NullComponent(Class<? extends Record> entry, Component component, Executable call) {

        @Override
        public String toString() {
            return entry.getSimpleName() + "." + component.text();
        }
    }

    private static List<NullComponent> nullComponents() {
        Doc doc = new Doc(1, DRAFT);
        CallFailure failure = new CallFailure(CallPhase.ACTION, StatesWritten.NONE, new IllegalStateException(BOOM));
        return List.of(
                new NullComponent(FlowEntry.Hop.class, Component.HOP, () ->
                        new FlowEntry.Hop(null, Optional.empty(), AT)),
                new NullComponent(FlowEntry.Hop.class, Component.RECOVERY, () ->
                        new FlowEntry.Hop(record(doc), null, AT)),
                new NullComponent(FlowEntry.Hop.class, Component.AT, () ->
                        new FlowEntry.Hop(record(doc), Optional.empty(), null)),
                new NullComponent(FlowEntry.Recovery.class, Component.FAILED, () ->
                        new FlowEntry.Recovery(null, REASON, Optional.empty(), Optional.empty())),
                new NullComponent(FlowEntry.Recovery.class, Component.REASON, () ->
                        new FlowEntry.Recovery(SUBMIT, null, Optional.empty(), Optional.empty())),
                new NullComponent(FlowEntry.Recovery.class, Component.CAUSE, () ->
                        new FlowEntry.Recovery(SUBMIT, REASON, null, Optional.empty())),
                new NullComponent(FlowEntry.Recovery.class, Component.KIND, () ->
                        new FlowEntry.Recovery(SUBMIT, REASON, Optional.empty(), null)),
                new NullComponent(FlowEntry.Start.class, Component.START, () -> new FlowEntry.Start(null, AT)),
                new NullComponent(FlowEntry.Start.class, Component.AT, () ->
                        new FlowEntry.Start(start(doc, new Doc(2, DRAFT)), null)),
                new NullComponent(FlowEntry.Failed.class, Component.FAILURE, () -> new FlowEntry.Failed(null, AT)),
                new NullComponent(FlowEntry.Failed.class, Component.AT, () -> new FlowEntry.Failed(failure, null)));
    }

    private static List<NullComponent> nullComponentsOfARejection() {
        Doc doc = new Doc(1, DRAFT);
        return List.of(
                new NullComponent(FlowEntry.Rejected.class, Component.KEY, () ->
                        new FlowEntry.Rejected(null, doc, DRAFT, SUBMIT, RejectionKind.NO_TRANSITION,
                                REJECTION, Optional.empty(), Optional.empty(), AT)),
                new NullComponent(FlowEntry.Rejected.class, Component.ENTITY, () ->
                        new FlowEntry.Rejected(DOCS, null, DRAFT, SUBMIT, RejectionKind.NO_TRANSITION,
                                REJECTION, Optional.empty(), Optional.empty(), AT)),
                new NullComponent(FlowEntry.Rejected.class, Component.FROM, () ->
                        new FlowEntry.Rejected(DOCS, doc, null, SUBMIT, RejectionKind.NO_TRANSITION,
                                REJECTION, Optional.empty(), Optional.empty(), AT)),
                new NullComponent(FlowEntry.Rejected.class, Component.TRANSITION, () ->
                        new FlowEntry.Rejected(DOCS, doc, DRAFT, null, RejectionKind.NO_TRANSITION,
                                REJECTION, Optional.empty(), Optional.empty(), AT)),
                new NullComponent(FlowEntry.Rejected.class, Component.KIND, () ->
                        new FlowEntry.Rejected(DOCS, doc, DRAFT, SUBMIT, null, REJECTION, Optional.empty(),
                                Optional.empty(), AT)),
                new NullComponent(FlowEntry.Rejected.class, Component.REASON, () ->
                        new FlowEntry.Rejected(DOCS, doc, DRAFT, SUBMIT, RejectionKind.NO_TRANSITION, null,
                                Optional.empty(), Optional.empty(), AT)),
                new NullComponent(FlowEntry.Rejected.class, Component.DETAIL, () ->
                        new FlowEntry.Rejected(DOCS, doc, DRAFT, SUBMIT, RejectionKind.NO_TRANSITION,
                                REJECTION, null, Optional.empty(), AT)),
                new NullComponent(FlowEntry.Rejected.class, Component.GUARD, () ->
                        new FlowEntry.Rejected(DOCS, doc, DRAFT, SUBMIT, RejectionKind.NO_TRANSITION,
                                REJECTION, Optional.empty(), null, AT)),
                new NullComponent(FlowEntry.Rejected.class, Component.AT, () ->
                        new FlowEntry.Rejected(DOCS, doc, DRAFT, SUBMIT, RejectionKind.NO_TRANSITION,
                                REJECTION, Optional.empty(), Optional.empty(), null)));
    }

    @Test
    void everyEntryRefusesANullComponentByName() {
        for (NullComponent absent : Stream.concat(nullComponents().stream(), nullComponentsOfARejection().stream())
                .toList()) {
            NullPointerException error =
                    assertThrows(NullPointerException.class, absent.call(), absent.toString());
            assertTrue(error.getMessage().startsWith(absent.component().text() + " "),
                    absent + ": " + error.getMessage());
        }
    }

    @Test
    void entriesCompareByTheirComponents() {
        Doc doc = new Doc(1, DRAFT);
        FlowEntry.Recovery recovery =
                new FlowEntry.Recovery(SUBMIT, REVIEWER_UNAVAILABLE, Optional.empty(), Optional.empty());
        assertEquals(new FlowEntry.Hop(record(doc), Optional.of(recovery), AT),
                new FlowEntry.Hop(record(doc), Optional.of(recovery), Instant.ofEpochSecond(1)));
        assertNotEquals(new FlowEntry.Hop(record(doc), Optional.of(recovery), AT),
                new FlowEntry.Hop(record(doc), Optional.empty(), AT));
        assertNotEquals(new FlowEntry.Hop(record(doc), Optional.empty(), AT),
                new FlowEntry.Hop(record(doc), Optional.empty(), Instant.ofEpochSecond(2)));
        assertEquals(new FlowEntry.Start(start(doc, doc), AT), new FlowEntry.Start(start(doc, doc), AT));
        assertEquals(new FlowEntry.Rejected(DOCS, doc, DRAFT, SUBMIT, RejectionKind.GUARD, CLOSED,
                        Optional.empty(), Optional.of(new GuardName("Ready")), AT),
                new FlowEntry.Rejected(DOCS, doc, DRAFT, SUBMIT, RejectionKind.GUARD, CLOSED,
                        Optional.empty(), Optional.of(new GuardName("Ready")), AT));
        assertEquals(AT, new FlowEntry.Start(start(doc, doc), AT).at());
    }

    @Test
    void aFailedEntryPrintsItsExceptionAsTheExceptionDoes() {
        IllegalStateException error = new IllegalStateException(REVIEWER_UNAVAILABLE);
        FlowEntry.Failed failed = new FlowEntry.Failed(
                new CallFailure(CallPhase.ACTION, StatesWritten.NONE, error), AT);
        assertEquals("Failed[failure=CallFailure[phase=ACTION, statesWritten=NONE, error=" + error + "], at=" + AT
                + "]", failed.toString());
    }
}
