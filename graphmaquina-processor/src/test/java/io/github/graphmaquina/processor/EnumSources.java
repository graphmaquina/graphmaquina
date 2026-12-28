package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Sources of enums: those whose constants are a letter and a running number ({@code S0, S1, S2, ...}), for tests that
 * generate a machine of the size they choose, and those of the states or the transitions a test names.
 */
final class EnumSources {

    private EnumSources() { }

    /** The enum {@code type}, of a named package, whose {@code count} constants are {@code prefix} and an index. */
    static String numbered(TypeName type, char prefix, int count) {
        return declaring(type, IntStream.range(0, count).mapToObj((int index) -> prefix + Integer.toString(index)));
    }

    /** The same as an enum of rejection reasons, whose words are the names of its constants. */
    static String reasons(TypeName type, char prefix, int count) {
        String declaration = "enum " + type.simpleName();
        return numbered(type, prefix, count)
                .replace(declaration, declaration + " implements io.github.graphmaquina.api.RejectionReason");
    }

    /** The enum {@code type}, of a named package, whose constants are {@code states}. */
    static String states(TypeName type, List<StateName> states) {
        return declaring(type, states.stream().map(StateName::value));
    }

    /** The enum {@code type}, of a named package, whose constants are {@code transitions}. */
    static String transitions(TypeName type, List<TransitionName> transitions) {
        return declaring(type, transitions.stream().map(TransitionName::value));
    }

    private static String declaring(TypeName type, Stream<String> constants) {
        return Fixtures.declaring(type.topLevelPackage()) + "public enum " + type.simpleName()
                + constants.collect(Collectors.joining(", ", " { ", " }\n"));
    }
}
