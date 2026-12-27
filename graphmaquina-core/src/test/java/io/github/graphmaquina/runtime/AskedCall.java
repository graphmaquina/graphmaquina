package io.github.graphmaquina.runtime;

import io.github.graphmaquina.api.CallOrigin;
import io.github.graphmaquina.api.CallPhase;
import io.github.graphmaquina.api.CallRequest;
import io.github.graphmaquina.api.MachineCall;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.OutcomeStatus;
import io.github.graphmaquina.api.StatesWritten;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.fixtures.Keys;
import java.util.Optional;

/** What a {@link MachineCall}, which is equal only to itself, asked of which machine, and who made it. */
record AskedCall(MachineKey<?, ?, ?> key, CallRequest request, Optional<Enum<?>> transition, CallOrigin origin) {

    /** The call that most tests of the observers make. */
    static final AskedCall SUBMIT_OF_A_DOC = execute(Keys.DOCS, DocTransition.SUBMIT);

    static AskedCall of(MachineCall call) {
        return new AskedCall(call.key(), call.request(), call.transition(), call.origin());
    }

    static <T extends Enum<T>> AskedCall execute(MachineKey<?, ?, T> key, T transition) {
        return new AskedCall(key, CallRequest.EXECUTE, Optional.of(transition), CallOrigin.APPLICATION);
    }

    /** A call of the application that requests no identifier. */
    static AskedCall unnamed(MachineKey<?, ?, ?> key, CallRequest request) {
        return new AskedCall(key, request, Optional.empty(), CallOrigin.APPLICATION);
    }

    static AskedCall watchReaction(MachineKey<?, ?, ?> key) {
        return new AskedCall(key, CallRequest.REEVALUATE, Optional.empty(), CallOrigin.WATCH_REACTION);
    }

    static AskedCall automaticStep(MachineKey<?, ?, ?> key) {
        return new AskedCall(key, CallRequest.ADVANCE, Optional.empty(), CallOrigin.AUTOMATIC_STEP);
    }

    CallEvent started() {
        return new CallEvent.Started(this);
    }

    CallEvent completed(OutcomeStatus status) {
        return new CallEvent.Completed(this, status);
    }

    CallEvent failed(CallPhase phase, StatesWritten written, Class<? extends Throwable> error) {
        return new CallEvent.Failed(this, phase, written, error);
    }
}
