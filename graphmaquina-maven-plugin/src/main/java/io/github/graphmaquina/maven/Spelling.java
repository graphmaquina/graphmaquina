package io.github.graphmaquina.maven;

import lombok.NonNull;

import java.util.Locale;

/**
 * How the text of an enum constant is written where it leaves the plugin, taken from the name of the constant.
 *
 * @param value the text
 */
record Spelling(@NonNull String value) {

    /** {@code constant} in camel case: {@code classesOutput} for {@code CLASSES_OUTPUT}. */
    static Spelling camelCase(Enum<?> constant) {
        StringBuilder spelled = new StringBuilder();
        for (String word : constant.name().split("_")) {
            spelled.append(spelled.isEmpty() ? word.toLowerCase(Locale.ROOT)
                    : word.charAt(0) + word.substring(1).toLowerCase(Locale.ROOT));
        }
        return new Spelling(spelled.toString());
    }

    /** {@code constant} in lower case, its words joined by dashes: {@code export-dot} for {@code EXPORT_DOT}. */
    static Spelling kebabCase(Enum<?> constant) {
        return new Spelling(constant.name().toLowerCase(Locale.ROOT).replace('_', '-'));
    }

    @Override
    public String toString() {
        return value;
    }
}
