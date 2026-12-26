package io.github.graphmaquina.api;

import io.github.graphmaquina.name.ActionName;
import lombok.NonNull;

/** Named action. The name is what gets drawn and what messages carry. */
public sealed interface ActionRef<E, S extends Enum<S>, T extends Enum<T>> permits ActionRef.Sync, ActionRef.Async {

    ActionName name();

    boolean isAsync();

    /** A synchronous {@link ActionRef}. */
    record Sync<E, S extends Enum<S>, T extends Enum<T>>(@NonNull ActionName name,
                                                         @NonNull TransitionAction<E, S, T> action)
            implements ActionRef<E, S, T> {
        @Override
        public boolean isAsync() {
            return false;
        }
    }

    /** An asynchronous {@link ActionRef}. */
    record Async<E, S extends Enum<S>, T extends Enum<T>>(@NonNull ActionName name,
                                                          @NonNull AsyncTransitionAction<E, S, T> action)
            implements ActionRef<E, S, T> {
        @Override
        public boolean isAsync() {
            return true;
        }
    }
}
