package io.github.graphmaquina.gradle;

import lombok.RequiredArgsConstructor;

import java.util.List;
import java.util.Optional;

/**
 * The options of javac whose value the plugin reads from the compiler arguments. {@link #toString()} answers the
 * option as javac spells it.
 */
@RequiredArgsConstructor
enum JavacOption {

    /** The Java release javac compiles at, given as {@code --release N} or {@code --release=N}. */
    RELEASE("--release", true),

    /** The charset of the sources, given as {@code -encoding <name>} alone. */
    ENCODING("-encoding", false),

    /** The annotation processors to run, given as {@code -processor <list>} alone. */
    PROCESSOR("-processor", false);

    private final String spelling;

    /** Whether javac also takes the value after an equals sign, in the same argument. */
    private final boolean joined;

    /**
     * The value javac takes for this option from {@code arguments}, which is that of its last occurrence: the argument
     * that follows it, or, for an option that admits it, what follows an equals sign in the same argument; empty when
     * no occurrence carries a value. {@code arguments} may hold {@code null}, as Gradle's own list may.
     */
    Optional<String> lastValueText(List<String> arguments) {
        Optional<String> last = Optional.empty();
        for (int index = 0; index < arguments.size(); index++) {
            String argument = arguments.get(index);
            if (spelling.equals(argument) && index + 1 < arguments.size()) {
                index++;
                last = Optional.ofNullable(arguments.get(index));
            } else if (joined && argument != null && argument.startsWith(spelling + '=')) {
                last = Optional.of(argument.substring(spelling.length() + 1));
            }
        }
        return last;
    }

    @Override
    public String toString() {
        return spelling;
    }
}
