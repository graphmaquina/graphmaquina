package io.github.graphmaquina.runtime;

import java.util.Locale;
import java.util.stream.Stream;
import org.junit.jupiter.params.converter.SimpleArgumentConverter;

/**
 * Reads a text argument of a parameterized test, written in lower case with hyphens or spaces, as the constant of the
 * parameter's enum it names; a text that names none fails the test.
 */
final class EnumArgument extends SimpleArgumentConverter {

    @Override
    protected Object convert(Object source, Class<?> targetType) {
        String name = source.toString().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        return Stream.of(targetType.getEnumConstants())
                .filter((Object constant) -> ((Enum<?>) constant).name().equals(name))
                .findFirst().orElseThrow();
    }
}
