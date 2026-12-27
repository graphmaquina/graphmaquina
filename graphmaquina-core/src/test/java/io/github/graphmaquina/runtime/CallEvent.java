package io.github.graphmaquina.runtime;

import io.github.graphmaquina.api.CallPhase;
import io.github.graphmaquina.api.OutcomeStatus;
import io.github.graphmaquina.api.StatesWritten;

/** What an observer heard of a call, in parts that a test compares. */
sealed interface CallEvent {

    /** The call started. */
    record Started(AskedCall call) implements CallEvent { }

    /** The call ended in an outcome of {@code status}. */
    record Completed(AskedCall call, OutcomeStatus status) implements CallEvent { }

    /** The call ended in a throwable of the class {@code error}. */
    record Failed(AskedCall call, CallPhase phase, StatesWritten written, Class<? extends Throwable> error)
            implements CallEvent { }
}
