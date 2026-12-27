package io.github.graphmaquina.runtime;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Named;

/** An operation of a state machine that a test calls through a function, under the name of its method. */
@Getter
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
enum Operation {

    EXECUTE("execute"), REEVALUATE("reevaluate"), ADVANCE("advance"), ELIGIBILITY("eligibility");

    private final String method;

    /** {@code call}, which calls this operation, under its name. */
    <C> Named<C> by(C call) {
        return Named.of(method, call);
    }
}
