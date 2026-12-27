package io.github.graphmaquina.codegen.internal;

import lombok.NonNull;

/**
 * A top-level type the generator writes, in the words a refusal names it with, such as {@code the vocabulary generated
 * for the machine pay.Orders in package pay}.
 *
 * @param description those words, as a {@link Subject.Type} gives them
 */
public record GeneratedUnit(@NonNull String description) {

    /** Opens the refusal of a name the unit has to write and cannot, {@code nameDescription}: the reason follows. */
    public String describeUnnameable(@NonNull String nameDescription) {
        return description + " cannot name " + nameDescription + ": ";
    }
}
