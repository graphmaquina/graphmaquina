package io.github.graphmaquina.annotation.internal;

import java.util.Locale;

/**
 * A static method that every machine's companion declares and that answers the machine's definition. This is the one
 * declaration of their names, which the processor writes and the generator's export looks up. Internal processor SPI:
 * applications must not use it directly.
 */
public enum CompanionMethod {
    /** Builds the definition from the collaborators it takes. */
    GRAPH,
    /** Builds the definition with no collaborator bound. */
    STRUCTURE;

    /** The name of the method as the companion declares it. */
    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
