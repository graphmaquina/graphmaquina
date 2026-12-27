package io.github.graphmaquina.runtime;

import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Named;

/** What leaves an eligibility check without an answer, as the name of a case says it. */
@RequiredArgsConstructor
enum CheckFault {

    THROWING_GUARD("a guard that throws"), NULL_VERDICT("a null verdict"), NULL_STATE("a null state");

    private final String text;

    /** {@code argument}, which has this fault, under its name. */
    <A> Named<A> in(A argument) {
        return Named.of(text, argument);
    }
}
