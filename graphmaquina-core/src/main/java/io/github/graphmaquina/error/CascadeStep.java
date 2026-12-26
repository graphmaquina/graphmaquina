package io.github.graphmaquina.error;

import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.internal.Texts;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.NonNull;

/**
 * An entity that was in flight when a call failed: its machine and its identity as it printed at that moment. It keeps
 * the text, never the identity itself, which the application may have changed since or may refuse to print again.
 *
 * @param key the machine the entity was running on
 * @param identityText what the identity printed; absent in the abort that poisons a cascade when printing threw an
 *     Error, which prints no identity
 */
public record CascadeStep(@NonNull MachineKey<?, ?, ?> key, @NonNull Optional<String> identityText) {

    private static final String ROUTE_SEPARATOR = " → ";

    /** {@code key#identity}, or the machine key alone when there is no identity. */
    @Override
    public String toString() {
        return identityText.isPresent() ? Texts.joinEntity(key, identityText.get()) : key.toString();
    }

    /** The steps of {@code route} in order, as the messages of the aborts print them. */
    static String joinRoute(List<CascadeStep> route) {
        return route.stream().map(CascadeStep::toString).collect(Collectors.joining(ROUTE_SEPARATOR));
    }
}
