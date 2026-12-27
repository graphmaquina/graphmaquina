package io.github.graphmaquina.test.internal;

import io.github.graphmaquina.api.MachineKey;
import lombok.Getter;
import lombok.NonNull;

/**
 * What a failure says it expected or found where no value stands for it. What was wanted and what was found are two
 * types, so that one cannot be handed over for the other where a method takes both. A
 * {@link io.github.graphmaquina.test.GraphAssertionError} holds the text and never one of these types, so a test
 * compares its {@code expected()} and its {@code actual()} with a String. The text of a constant is interned, as a
 * literal is, because that error adds the identity of two values that read alike and are not one instance.
 */
public sealed interface Wording {

    /** The words, as the failure holds and prints them. */
    String text();

    /** {@code value} as a failure holds it: the text of a wording, and anything else as it is. */
    static Object plain(Object value) {
        return value instanceof Wording wording ? wording.text() : value;
    }

    /** What an expectation wants, by the constant's name in words. */
    @Getter
    enum Wanted implements Wording {
        A_BLOCKED_AUTOMATIC_ATTEMPT,
        A_FAILED_AUTOMATIC_ATTEMPT,
        A_SCRIPTED_RESPONSE_OR_A_DEFAULT,
        A_STAGE_TO_AWAIT,
        AN_ABORTED_AUTOMATIC_STEP,
        AN_ANSWER_TO_READ,
        AN_EXCEPTION,
        AN_EXISTING_GOLDEN_RESOURCE,
        AN_INVOCATION,
        AN_OPEN_FIXTURE,
        COMPLETED,
        EMPTY,
        MATCHING_GOLDEN,
        NEVER_DECREASING,
        NO_CAUSE,
        NONE,
        NORMAL_RESULT;

        private final String text = LabelStyle.WORDS.label(this).intern();

        /** The same, but only of the machine of {@code key}. */
        public Wording of(MachineKey<?, ?, ?> key) {
            return new OfMachine(this, key);
        }
    }

    /** What an expectation found in the place of what it wants, by the constant's name in words. */
    @Getter
    enum Found implements Wording {
        A_DIRECTORY,
        CLOSED,
        COMPLETED_NORMALLY,
        NO_INVOCATION_ARRIVED,
        NO_RESPONSE_LEFT,
        NONE,
        TEST_THREAD_INTERRUPTED,
        TEST_WAIT_EXPIRED;

        private final String text = LabelStyle.WORDS.label(this).intern();
    }

    /** What an expectation wants of one machine and of no other, such as a failed automatic attempt. */
    record OfMachine(@NonNull Wanted wanted, @NonNull MachineKey<?, ?, ?> key) implements Wording {

        @Override
        public String text() {
            return wanted.text() + " of " + AutomaticSteps.describeMachine(key);
        }
    }
}
