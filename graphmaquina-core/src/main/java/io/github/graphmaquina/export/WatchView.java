package io.github.graphmaquina.export;

import io.github.graphmaquina.name.StateName;
import java.util.List;
import lombok.NonNull;

/**
 * One watch note: the state that declares it, the entity class of the peer machine, drawn by its simple name,
 * and its rendered rules.
 */
public record WatchView(@NonNull StateName state, @NonNull Class<?> peerEntity, @NonNull List<String> rules) {

    public WatchView {
        rules = List.copyOf(rules);
    }
}
