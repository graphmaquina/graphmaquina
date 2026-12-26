package io.github.graphmaquina.name;

import lombok.NonNull;

/** The name of a condition of a watch rule, as drawings, logs and messages report it. */
public record ConditionName(@NonNull String value) implements CallbackName, Comparable<ConditionName> {

    /** Refuses a blank text. */
    public ConditionName {
        if (value.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
    }

    /** The name of the condition that every peer is in {@code state}. */
    public static ConditionName allIn(@NonNull Enum<?> state) {
        return new ConditionName("allIn " + state.name());
    }

    /** The name of the condition that some peer is in {@code state}. */
    public static ConditionName anyIn(@NonNull Enum<?> state) {
        return new ConditionName("anyIn " + state.name());
    }

    /** The name of the condition that no peer is in {@code state}. */
    public static ConditionName noneIn(@NonNull Enum<?> state) {
        return new ConditionName("noneIn " + state.name());
    }

    @Override
    public int compareTo(ConditionName other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
