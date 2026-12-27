package io.github.graphmaquina.internal;

import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.name.StateName;
import java.util.List;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NonNull;

/**
 * A refusal the library words itself, whose text holds names known only when a graph is built or a call runs, so no
 * enum can declare it. Not part of the API.
 */
@EqualsAndHashCode
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public final class EngineReason implements RejectionReason {

    @Getter
    private final String text;

    /** The words of a caller that gives a text in place of a constant. */
    public static EngineReason of(@NonNull String text) {
        return new EngineReason(text);
    }

    /** The terminal {@code state}, which declares no policy, refuses every identifier. */
    public static EngineReason terminal(@NonNull StateName state) {
        return new EngineReason("terminal state " + state + " accepts no transitions");
    }

    /** A sub-machine that no parent holds in any of {@code nodes}, the states that bind it. */
    public static EngineReason detached(@NonNull List<Enum<?>> nodes) {
        return new EngineReason(nodes.stream().map((Enum<?> node) -> node.name())
                .collect(Collectors.joining(" or ", "no parent holds it in ", "")));
    }

    /** {@code exit} is an exit of the sub-machine bound to {@code state}: only the end of that sub-machine runs it. */
    public static EngineReason reservedExit(@NonNull Enum<?> exit, @NonNull Enum<?> state) {
        return new EngineReason(exit.name() + " leaves " + state.name() + " only when its sub-machine ends");
    }

    @Override
    public String toString() {
        return text;
    }
}
