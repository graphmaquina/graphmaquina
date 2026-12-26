package io.github.graphmaquina.gradle;

import lombok.NonNull;

import java.util.List;
import java.util.Optional;

/**
 * A {@code -proc:} compiler argument, by which a build tells javac whether to run annotation processors and whether to
 * write classes. It keeps the argument as the build spelled it, and two are equal when they are spelled alike: any
 * spelling other than {@link #NONE} and {@link #ONLY} is left to javac to judge, {@code -proc:NONE} included.
 */
record ProcessingArgument(@NonNull String value) {

    private static final String PREFIX = "-proc:";

    /** javac runs no annotation processor. */
    static final ProcessingArgument NONE = new ProcessingArgument(PREFIX + "none");

    /** javac runs the annotation processors and writes no class. */
    static final ProcessingArgument ONLY = new ProcessingArgument(PREFIX + "only");

    /** The last {@code -proc:} argument of {@code arguments}, the one javac takes; empty when there is none. */
    static Optional<ProcessingArgument> lastOf(List<String> arguments) {
        Optional<ProcessingArgument> last = Optional.empty();
        for (String argument : arguments) {
            if (argument.startsWith(PREFIX)) {
                last = Optional.of(new ProcessingArgument(argument));
            }
        }
        return last;
    }

    @Override
    public String toString() {
        return value;
    }
}
