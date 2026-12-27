package io.github.graphmaquina.runtime;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** An option that the tests pass to a tool of the JDK, {@code java} or {@code javap}. */
@Getter
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
enum JdkOption {

    /** The class path, given by the argument that follows; both tools take it. */
    CLASS_PATH("-cp"),
    /** Prints the code of each method; of {@code javap}. */
    CODE("-c"),
    /** Prints the private members too; of {@code javap}. */
    PRIVATE_MEMBERS("-p");

    private final String text;
}
