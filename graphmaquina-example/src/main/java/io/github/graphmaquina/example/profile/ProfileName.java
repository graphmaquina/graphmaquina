package io.github.graphmaquina.example.profile;

import lombok.NonNull;

/** The name a user gives to a {@link Profile}. It refuses a blank text, which names nobody. */
public record ProfileName(@NonNull String value) {

    public ProfileName {
        if (value.isBlank()) {
            throw new IllegalArgumentException("the name of a profile must not be blank");
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
