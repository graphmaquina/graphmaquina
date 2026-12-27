package io.github.graphmaquina.gradle;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * The settings of a compilation that its generation is given, each with the option of javac that gives it as a
 * compiler argument. {@link #toString()} answers the property of the compile task that gives it instead.
 */
@RequiredArgsConstructor
enum GenerationSetting {

    /** The Java release javac compiles at. */
    RELEASE(JavacOption.RELEASE),

    /** The charset of the sources. */
    ENCODING(JavacOption.ENCODING);

    /**
     * The option of javac that gives this setting.
     *
     * @return the option
     */
    @Getter(AccessLevel.PACKAGE)
    private final JavacOption option;

    @Override
    public String toString() {
        return "options." + Spelling.camelCase(this);
    }
}
