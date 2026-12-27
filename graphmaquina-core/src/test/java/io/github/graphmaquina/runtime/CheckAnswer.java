package io.github.graphmaquina.runtime;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.Eligibility;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.error.ReentrantTransitionException;

/** What a check of an entity answers to the guard of a running call that asks for it. */
enum CheckAnswer {
    ELIGIBLE,
    /** The check was refused, since the call holds the entity. */
    HELD;

    /** The answer of a check of {@code transition} for {@code entity}, which must be one of these. */
    static <E, S extends Enum<S>, T extends Enum<T>> CheckAnswer of(StateMachine<E, S, T> machine, E entity,
                                                                    T transition) {
        try {
            assertInstanceOf(Eligibility.Eligible.class, machine.eligibility(entity, transition));
            return ELIGIBLE;
        } catch (ReentrantTransitionException refused) {
            assertTrue(refused.getMessage().contains("of an entity that an enclosing call or check holds"),
                    refused.getMessage());
            return HELD;
        }
    }
}
