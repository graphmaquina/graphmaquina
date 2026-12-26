package io.github.graphmaquina.maven;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The javac options this plugin reads whose value is the argument after them. An option spelled with two dashes also
 * takes its value in its own argument, after an {@code =}. javac takes the last value it is given for each of them.
 */
enum JavacOption {

    /** The release javac compiles at, spelled {@code --release N} or {@code --release=N}. */
    RELEASE("--release"),

    /** The encoding javac reads the sources in. */
    ENCODING("-encoding"),

    /** The directory javac writes the classes into. */
    CLASSES_DIRECTORY("-d"),

    /** The directory the annotation processors write their sources into. */
    SOURCES_DIRECTORY("-s"),

    /** The list of the only annotation processors javac runs. */
    PROCESSOR("-processor"),

    /** The path of its own javac looks for annotation processors on, which takes the last path either name gives it. */
    PROCESSOR_PATH("-processorpath", "--processor-path"),

    /** The module path javac looks for annotation processors on, which it then takes alone. */
    PROCESSOR_MODULE_PATH("--processor-module-path");

    /** What the options that also take their value after an {@code =} start with. */
    private static final String LONG_PREFIX = "--";

    /** The arguments that spell this option when its value is the next one. */
    private final List<JavacArgument> spelled;

    JavacOption(String... spellings) {
        this.spelled = Stream.of(spellings).map(JavacArgument::new).toList();
    }

    /** Whether {@code argument} is this option, whose value is then the argument after it. */
    boolean isSpelledBy(JavacArgument argument) {
        return spelled.contains(argument);
    }

    /** The value {@code argument} gives this option after an {@code =}; empty when it gives none that way. */
    Optional<SettingValue> valueIn(JavacArgument argument) {
        return spelled.stream().map((JavacArgument option) -> option + "=")
            .filter((String prefix) -> prefix.startsWith(LONG_PREFIX) && argument.value().startsWith(prefix))
            .map((String prefix) -> new SettingValue(argument.value().substring(prefix.length())))
            .findFirst();
    }

    /** The option as a compiler argument spells it, by its first name when it has two. */
    @Override
    public String toString() {
        return spelled.get(0).toString();
    }
}
