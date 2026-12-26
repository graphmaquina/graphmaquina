package io.github.graphmaquina.maven;

import lombok.NonNull;

import java.nio.file.Path;

/**
 * The value the build gives one setting of the compiler, whatever the setting: the text of an element, of a property or
 * of a compiler argument. It is no description of the setting, which a refusal quotes. What the value names, such as a
 * directory or a charset, becomes the type of that thing where the setting is known.
 *
 * @param value the text, which may be empty
 */
record SettingValue(@NonNull String value) {

    /** What every expression Maven evaluates starts with. */
    private static final String EXPRESSION_PREFIX = "${";

    /** Whether Maven reads this value as {@code true} for a {@code boolean} parameter. */
    boolean isTrue() {
        return Boolean.parseBoolean(value);
    }

    /** Whether this value holds an expression, such as {@code ${project.basedir}}. */
    boolean holdsExpression() {
        return value.contains(EXPRESSION_PREFIX);
    }

    /** The path this value names, where the setting names a file or a directory. */
    Path path() {
        return Path.of(value);
    }

    @Override
    public String toString() {
        return value;
    }
}
