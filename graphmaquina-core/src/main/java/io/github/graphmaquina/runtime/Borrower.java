package io.github.graphmaquina.runtime;

import io.github.graphmaquina.internal.Subject;
import lombok.RequiredArgsConstructor;

/**
 * The callback that a context or a flow is lent to while it runs: only the thread running it may use what it was lent.
 */
@RequiredArgsConstructor
enum Borrower {
    /** A guard, which runs in its {@code test()}. */
    GUARD("test()"),
    /** An action, which runs in its {@code process()}. */
    ACTION("process()"),
    /** A post-commit hook, which the refusal names already. */
    HOOK("it");

    /** How the refusal names what the owner thread runs. */
    private final String description;

    /** Refuses {@code lent}, which this callback was lent, to a thread other than {@code owner}, which runs it. */
    String describeWrongThread(Subject lent, Thread owner) {
        return lent + " can only be used from the thread running " + description + ": " + owner.getName();
    }
}
