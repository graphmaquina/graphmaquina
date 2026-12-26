package io.github.graphmaquina.example.profile;

import lombok.NonNull;

/** The address a user gives to a {@link Profile}. It refuses a blank text, which leads nowhere. */
public record PostalAddress(@NonNull String value) {

    public PostalAddress {
        if (value.isBlank()) {
            throw new IllegalArgumentException("the address of a profile must not be blank");
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
