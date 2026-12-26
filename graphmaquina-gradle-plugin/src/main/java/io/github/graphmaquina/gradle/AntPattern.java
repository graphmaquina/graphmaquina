package io.github.graphmaquina.gradle;

import lombok.NonNull;

import java.util.Collection;
import java.util.Set;
import java.util.stream.Collectors;

/** An Ant-style pattern that selects files by their path, such as {@code **}{@code /*.java}; it is no path itself. */
record AntPattern(@NonNull String value) {

    /** The patterns {@code spellings} write, whatever their order. */
    static Set<AntPattern> setOf(Collection<String> spellings) {
        return spellings.stream().map(AntPattern::new).collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public String toString() {
        return value;
    }
}
