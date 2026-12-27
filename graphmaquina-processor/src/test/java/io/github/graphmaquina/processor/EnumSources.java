package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.TypeName;

/**
 * Sources of enums whose constants are a letter and a running number ({@code S0, S1, S2, ...}), for tests that
 * generate a machine of the size they choose.
 */
final class EnumSources {

    private EnumSources() { }

    /** The enum {@code type}, of a named package, whose {@code count} constants are {@code prefix} and an index. */
    static String numbered(TypeName type, char prefix, int count) {
        int dot = type.value().lastIndexOf('.');
        StringBuilder source = new StringBuilder("package " + type.value().substring(0, dot) + ";\npublic enum "
                + type.value().substring(dot + 1) + " { ");
        for (int index = 0; index < count; index++) {
            source.append(index == 0 ? "" : ", ").append(prefix).append(index);
        }
        return source.append(" }\n").toString();
    }
}
