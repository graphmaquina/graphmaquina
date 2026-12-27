package io.github.graphmaquina.gradle;

import lombok.NonNull;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * A {@code -proc:} compiler argument, by which a build tells javac whether to run annotation processors and whether to
 * write classes. It keeps the argument as the build spelled it, which a refusal quotes.
 */
record ProcessingArgument(@NonNull String value) {

    /** The last {@code -proc:} argument of {@code arguments}, the one javac takes; empty when there is none. */
    static Optional<ProcessingArgument> lastOf(List<String> arguments) {
        Optional<ProcessingArgument> last = Optional.empty();
        for (String argument : arguments) {
            if (JoinedJavacOption.PROCESSING.valueText(argument).isPresent()) {
                last = Optional.of(new ProcessingArgument(argument));
            }
        }
        return last;
    }

    /**
     * The mode this argument asks for, when it is spelled exactly as javac spells that mode; empty for any other
     * spelling, {@code -proc:NONE} included, which is left to javac to judge.
     */
    Optional<ProcessingMode> mode() {
        return Arrays.stream(ProcessingMode.values())
                .filter((ProcessingMode mode) -> mode.toString().equals(value)).findFirst();
    }

    @Override
    public String toString() {
        return value;
    }
}
