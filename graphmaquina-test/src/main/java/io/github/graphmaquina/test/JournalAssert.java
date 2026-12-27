package io.github.graphmaquina.test;

import io.github.graphmaquina.api.ActionRecord;
import io.github.graphmaquina.api.ActionStatus;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.test.internal.Checks;
import io.github.graphmaquina.test.internal.RootView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import lombok.NonNull;

/**
 * Chainable assertion over the journal of a failed call: the actions that actually ran, in the order they ran,
 * each with the status the engine left on it. The journal is not the list of committed records: an abort
 * commits nothing and still journals everything it started, and a call that failed during or after its commit
 * journals the actions whose effects happened, whatever was written. So the two views answer different questions.
 * {@link ActionStatus#THREW} is reported as the engine wrote it and is never translated: the engine also marks
 * an action THREW when it was still in flight while an abort unwound, not only when the action itself threw.
 * The list is copied when the view is built, so later edits to the caller's collection are not seen. A null
 * element, which only a subject built by hand can hold, matches no entry, and an expectation that lists the
 * actions or the statuses shows it as null.
 */
public final class JournalAssert {

    private static final ViewContext ROOT = RootView.JOURNAL.context();

    private final ViewContext context;
    private final List<ActionRecord> actual;

    /** The view of a journal that came from a failure view, which names it as that view's own. */
    JournalAssert(ViewContext context, List<ActionRecord> actual) {
        this.context = context;
        this.actual = actual == null ? null : Collections.unmodifiableList(new ArrayList<>(actual));
    }

    public static JournalAssert assertThat(List<ActionRecord> actual) {
        return new JournalAssert(ROOT, actual);
    }

    public JournalAssert hasSize(int expected) {
        List<ActionRecord> journal = Checks.subject(context, FixedProperty.SIZE, expected, actual);
        Checks.equal(context, FixedProperty.SIZE, expected, journal.size());
        return this;
    }

    public JournalAssert isEmpty() {
        List<ActionRecord> journal = Checks.subject(context, FixedProperty.SIZE, 0, actual);
        Checks.equal(context, FixedProperty.SIZE, 0, journal.size());
        return this;
    }

    /**
     * The action names in order and with their multiplicity: one entry per run, so an action that ran twice
     * appears twice.
     */
    public JournalAssert hasActionsExactly(ActionName... expected) {
        List<ActionName> wanted = List.of(expected);
        List<ActionRecord> journal = Checks.subject(context, FixedProperty.ACTIONS, wanted, actual);
        Checks.equal(context, FixedProperty.ACTIONS, wanted,
                journal.stream().map((ActionRecord entry) -> entry == null ? null : entry.action()).toList());
        return this;
    }

    public JournalAssert hasStatusesExactly(ActionStatus... expected) {
        List<ActionStatus> wanted = List.of(expected);
        List<ActionRecord> journal = Checks.subject(context, FixedProperty.STATUSES, wanted, actual);
        Checks.equal(context, FixedProperty.STATUSES, wanted,
                journal.stream().map((ActionRecord entry) -> entry == null ? null : entry.status()).toList());
        return this;
    }

    /**
     * Satisfied when some entry matches every argument at once, at any position. The entity is matched by
     * reference and everything else by value, so an entry that agrees on the edge, action, depth and status
     * but belongs to another instance does not satisfy it. The identifier is part of the match: two edges
     * that connect the same pair of states under different identifiers are different entries.
     */
    public <E, S extends Enum<S>, T extends Enum<T>> JournalAssert hasEntry(@NonNull MachineKey<E, S, T> key,
            @NonNull E entity, @NonNull S from, @NonNull T transition, @NonNull S to, @NonNull ActionName action,
            int depth, @NonNull ActionStatus status) {
        ActionRecord wanted = new ActionRecord(key, entity, from, transition, to, action, depth, status);
        List<ActionRecord> journal = Checks.subject(context, FixedProperty.ENTRY, wanted, actual);
        boolean found = journal.stream().anyMatch((ActionRecord entry) -> entry != null
                && entry.key().equals(key) && entry.entity() == entity
                && entry.from() == from && entry.transition() == transition && entry.to() == to
                && entry.action().equals(action) && entry.depth() == depth && entry.status() == status);
        if (!found) {
            Checks.fail(context, FixedProperty.ENTRY, wanted, journal);
        }
        return this;
    }
}
