package io.github.graphmaquina.maven;

import lombok.NonNull;

/**
 * The phase an execution is bound to. A POM may name any, {@code none} and phases of no lifecycle included, so this is
 * no closed set, unlike the ones of {@link DefaultPhase}.
 *
 * @param value the phase, as Maven or a POM spells it
 */
record Phase(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
